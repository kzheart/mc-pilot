package com.mct.mixin;

import com.mct.core.motion.MotionRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class MouseMotionMixin {
    @Shadow private boolean hasResolutionChanged;

    @Inject(method = "onCursorPos(JDD)V", at = @At("HEAD"))
    private void mct$physicalMove(long window, double x, double y, CallbackInfo ci) {
        var mouse = (Mouse) (Object) this;
        if (hasResolutionChanged || !mouse.isCursorLocked()) return;
        var client = MinecraftClient.getInstance();
        if (window == client.getWindow().getHandle() && client.isWindowFocused())
            MotionRuntime.getInstance().onPhysicalMouseDelta(x - mouse.getX(), y - mouse.getY());
    }
}
