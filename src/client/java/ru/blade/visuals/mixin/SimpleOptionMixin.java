package ru.blade.visuals.mixin;

import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(OptionInstance.class)
public class SimpleOptionMixin<T> {
    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private void bypassGammaLimit(T value, CallbackInfo ci) {
        if (value instanceof Double d && d > 1.0) {
            ci.cancel();
        }
    }
}
