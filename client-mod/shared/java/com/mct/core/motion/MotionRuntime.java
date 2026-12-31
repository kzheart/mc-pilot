package com.mct.core.motion;

import com.mct.core.input.MouseInputBridge;
import com.mct.mixin.HandledScreenAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

public final class MotionRuntime extends MotionRuntimeBase<MinecraftClient> {
    private static final MotionRuntime INSTANCE = new MotionRuntime();

    private MotionRuntime() {}
    public static MotionRuntime getInstance() { return INSTANCE; }

    private GameSnapshot game(MinecraftClient client) {
        var screen = client.currentScreen;
        return game(client.world, client.player != null, client.isPaused(),
                client.player != null && !client.player.isAlive(), screen, screen instanceof HandledScreen<?>);
    }

    @Override protected FrameSnapshot frame(MinecraftClient client, TargetRequest request) {
        var player = client.player;
        var window = client.getWindow();
        return new FrameSnapshot(game(client), player == null ? 0 : player.getYaw(), player == null ? 0 : player.getPitch(),
                player == null ? 0 : player.getX(), player == null ? 0 : player.getEyeY(), player == null ? 0 : player.getZ(),
                client.mouse.getX() * window.getScaledWidth() / Math.max(1, window.getWidth()),
                client.mouse.getY() * window.getScaledHeight() / Math.max(1, window.getHeight()),
                resolve(client, request.lookTarget), slot(client, request.slot));
    }

    @Override protected void applyFrame(MinecraftClient client, FrameOutput output, Object owner) {
        if (output.deltaYawDeg != 0 || output.deltaPitchDeg != 0)
            client.player.changeLookDirection(output.deltaYawDeg / 0.15D, output.deltaPitchDeg / 0.15D);
        if (output.moveCursor) {
            var window = client.getWindow();
            cursor(owner, (MouseInputBridge) client.mouse, window.getHandle(),
                    output.nextCursorScaledX * window.getWidth() / window.getScaledWidth(),
                    output.nextCursorScaledY * window.getHeight() / window.getScaledHeight(), output.click);
        }
    }

    @Override protected TickSnapshot tick(MinecraftClient client, TargetRequest request) {
        var player = client.player;
        return new TickSnapshot(game(client), player == null ? 0 : player.getX(), player == null ? 0 : player.getY(),
                player == null ? 0 : player.getZ(), player == null ? 0 : player.getYaw(),
                player == null ? 0 : player.getPitch(), player != null && player.isOnGround(),
                crosshair(client), resolve(client, request.useTarget));
    }

    private static CrosshairSnapshot crosshair(MinecraftClient client) {
        var hit = client.crosshairTarget;
        if (client.player == null || hit == null || hit.getType() == HitResult.Type.MISS) return CrosshairSnapshot.NONE;
        double distance = client.player.getEyePos().distanceTo(hit.getPos());
        if (hit instanceof EntityHitResult entity)
            return CrosshairSnapshot.entity(entity.getEntity().getId(), distance);
        if (hit instanceof BlockHitResult block) {
            var pos = block.getBlockPos();
            return CrosshairSnapshot.block(pos.getX(), pos.getY(), pos.getZ(), distance);
        }
        return CrosshairSnapshot.NONE;
    }

    private static TargetSnapshot resolve(MinecraftClient client, MotionTarget target) {
        if (target == null || client.world == null) return null;
        return switch (target.kind) {
            case ENTITY -> {
                var entity = client.world.getEntityById(target.entityId);
                if (entity == null || !entity.isAlive()) yield null;
                double y = switch (target.anchor) {
                    case EYES -> entity.getEyeY();
                    case CENTER -> entity.getY() + entity.getHeight() / 2.0;
                    case FEET -> entity.getY();
                };
                yield new TargetSnapshot(target, entity.getX(), y, entity.getZ());
            }
            case BLOCK -> {
                var pos = new BlockPos((int) target.x, (int) target.y, (int) target.z);
                yield client.world.getBlockState(pos).isAir() ? null
                        : new TargetSnapshot(target, target.x + .5, target.y + .5, target.z + .5);
            }
            case POINT -> new TargetSnapshot(target, target.x, target.y, target.z);
            case ANGLES -> null; // The engine consumes yaw/pitch directly.
        };
    }

    private static TargetSnapshot slot(MinecraftClient client, int index) {
        if (index < 0 || !(client.currentScreen instanceof HandledScreen<?> screen)) return null;
        var slots = screen.getScreenHandler().slots;
        if (index >= slots.size()) return null;
        var slot = slots.get(index);
        if (!slot.isEnabled()) return null;
        var origin = (HandledScreenAccessor) screen;
        return TargetSnapshot.slot(index, origin.mct$getX() + slot.x + 8, origin.mct$getY() + slot.y + 8);
    }
}
