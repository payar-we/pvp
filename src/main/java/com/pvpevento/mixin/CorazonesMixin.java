package com.pvpevento.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Muestra los corazones en el creativo vulnerable del evento. */
@Mixin(MultiPlayerGameMode.class)
public class CorazonesMixin {
    @Inject(method = "canHurtPlayer", at = @At("HEAD"), cancellable = true)
    private void pvp$corazones(CallbackInfoReturnable<Boolean> info) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.getAbilities().instabuild && !player.getAbilities().invulnerable) {
            info.setReturnValue(true);
        }
    }
}
