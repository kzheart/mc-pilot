package com.mct.mixin;

import com.mct.core.motion.MotionRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMotionMixin {
    // Only CallbackInfo is stable across the float, RenderTickCounter and DeltaTracker signatures.
    @Inject(method = "render", at = @At("HEAD"))
    private void mct$beforeRender(CallbackInfo ci) {
        MotionRuntime.getInstance().onRenderFrame(MinecraftClient.getInstance());
    }
}
