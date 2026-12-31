package com.mct.core.motion;

import com.mct.core.input.MouseInputBridge;
import com.mct.mixin.HandledScreenAccessor;
import com.mct.version.ClientVersionModulesHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;

public final class MotionRuntime extends MotionRuntimeBase<Minecraft> {
    private static final MotionRuntime INSTANCE = new MotionRuntime();

    private MotionRuntime() {}
    public static MotionRuntime getInstance() { return INSTANCE; }

    private GameSnapshot game(Minecraft client) {
        var screen = ClientVersionModulesHolder.get().compatibility().getScreen(client);
        return game(client.level, client.player != null, client.isPaused(),
                client.player != null && !client.player.isAlive(), screen, screen instanceof AbstractContainerScreen<?>);
    }

    @Override protected FrameSnapshot frame(Minecraft client, TargetRequest request) {
        var player = client.player;
        var window = client.getWindow();
        return new FrameSnapshot(game(client), player == null ? 0 : player.getYRot(), player == null ? 0 : player.getXRot(),
                player == null ? 0 : player.getX(), player == null ? 0 : player.getEyeY(), player == null ? 0 : player.getZ(),
                client.mouseHandler.xpos() * window.getGuiScaledWidth() / Math.max(1, window.getScreenWidth()),
                client.mouseHandler.ypos() * window.getGuiScaledHeight() / Math.max(1, window.getScreenHeight()),
                resolve(client, request.lookTarget), slot(client, request.slot));
    }

    @Override protected void applyFrame(Minecraft client, FrameOutput output, Object owner) {
        if (output.deltaYawDeg != 0 || output.deltaPitchDeg != 0)
            client.player.turn(output.deltaYawDeg / 0.15D, output.deltaPitchDeg / 0.15D);
        if (output.moveCursor) {
            var window = client.getWindow();
            cursor(owner, (MouseInputBridge) client.mouseHandler, window.handle(),
                    output.nextCursorScaledX * window.getScreenWidth() / window.getGuiScaledWidth(),
                    output.nextCursorScaledY * window.getScreenHeight() / window.getGuiScaledHeight(), output.click);
        }
    }

    @Override protected TickSnapshot tick(Minecraft client, TargetRequest request) {
        var player = client.player;
        return new TickSnapshot(game(client), player == null ? 0 : player.getX(), player == null ? 0 : player.getY(),
                player == null ? 0 : player.getZ(), player == null ? 0 : player.getYRot(),
                player == null ? 0 : player.getXRot(), player != null && player.onGround(),
                crosshair(client), resolve(client, request.useTarget));
    }

    private static CrosshairSnapshot crosshair(Minecraft client) {
        var hit = client.hitResult;
        if (client.player == null || hit == null || hit.getType() == HitResult.Type.MISS) return CrosshairSnapshot.NONE;
        double distance = client.player.getEyePosition().distanceTo(hit.getLocation());
        if (hit instanceof EntityHitResult entity)
            return CrosshairSnapshot.entity(entity.getEntity().getId(), distance);
        if (hit instanceof BlockHitResult block) {
            var pos = block.getBlockPos();
            return CrosshairSnapshot.block(pos.getX(), pos.getY(), pos.getZ(), distance);
        }
        return CrosshairSnapshot.NONE;
    }

    private static TargetSnapshot resolve(Minecraft client, MotionTarget target) {
        if (target == null || client.level == null) return null;
        return switch (target.kind) {
            case ENTITY -> {
                var entity = client.level.getEntity(target.entityId);
                if (entity == null || !entity.isAlive()) yield null;
                double y = switch (target.anchor) {
                    case EYES -> entity.getEyeY();
                    case CENTER -> entity.getY() + entity.getBbHeight() / 2.0;
                    case FEET -> entity.getY();
                };
                yield new TargetSnapshot(target, entity.getX(), y, entity.getZ());
            }
            case BLOCK -> {
                var pos = new BlockPos((int) target.x, (int) target.y, (int) target.z);
                yield client.level.getBlockState(pos).isAir() ? null
                        : new TargetSnapshot(target, target.x + .5, target.y + .5, target.z + .5);
            }
            case POINT -> new TargetSnapshot(target, target.x, target.y, target.z);
            case ANGLES -> null; // The engine consumes yaw/pitch directly.
        };
    }

    private static TargetSnapshot slot(Minecraft client, int index) {
        if (index < 0 || !(ClientVersionModulesHolder.get().compatibility().getScreen(client) instanceof AbstractContainerScreen<?> screen)) return null;
        var slots = screen.getMenu().slots;
        if (index >= slots.size()) return null;
        var slot = slots.get(index);
        if (!slot.isActive()) return null;
        var origin = (HandledScreenAccessor) screen;
        return TargetSnapshot.slot(index, origin.mct$getX() + slot.x + 8, origin.mct$getY() + slot.y + 8);
    }
}
