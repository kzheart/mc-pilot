package com.mct.mixin;

import com.mct.core.motion.MotionRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseMotionMixin {
    @Shadow private boolean ignoreFirstMove;

    @Inject(method = "onMove(JDD)V", at = @At("HEAD"))
    private void mct$physicalMove(long window, double x, double y, CallbackInfo ci) {
        var mouse = (MouseHandler) (Object) this;
        if (ignoreFirstMove || !mouse.isMouseGrabbed()) return;
        var client = Minecraft.getInstance();
        if (window == client.getWindow().handle() && client.isWindowActive())
            MotionRuntime.getInstance().onPhysicalMouseDelta(x - mouse.xpos(), y - mouse.ypos());
    }
}
