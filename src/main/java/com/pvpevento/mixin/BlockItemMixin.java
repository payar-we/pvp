package com.pvpevento.mixin;

import com.pvpevento.Partida;
import com.pvpevento.PvpEvento;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Durante la partida solo se pueden poner yunques y las dos mesas. */
@Mixin(BlockItem.class)
public class BlockItemMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void pvp$limitar(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> info) {
        if (context.getPlayer() instanceof ServerPlayer p && Partida.jugando(p)
                && !PvpEvento.permitido(((BlockItem) (Object) this).getBlock())) {
            info.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "place", at = @At("RETURN"))
    private void pvp$anotar(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> info) {
        if (context.getPlayer() instanceof ServerPlayer p && Partida.jugando(p) && info.getReturnValue().consumesAction()) {
            Partida.anotar(p.serverLevel(), context.getClickedPos());
        }
    }
}
