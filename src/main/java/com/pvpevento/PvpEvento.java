package com.pvpevento;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class PvpEvento implements ModInitializer {
    public static final Item CORONA = Registry.register(BuiltInRegistries.ITEM,
            ResourceLocation.fromNamespaceAndPath("pvpevento", "corona"),
            new Item(new Item.Properties().stacksTo(1).component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)));

    /** Los unicos bloques que se pueden poner durante el evento. */
    public static boolean permitido(Block block) {
        return block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL || block == Blocks.DAMAGED_ANVIL
                || block == Blocks.ENCHANTING_TABLE || block == Blocks.SMITHING_TABLE;
    }

    private static boolean prohibido(Item item) {
        return item instanceof BucketItem || item instanceof SolidBucketItem || item instanceof SpawnEggItem
                || item instanceof FlintAndSteelItem || item instanceof FireChargeItem || item instanceof EndCrystalItem
                || item instanceof ArmorStandItem || item instanceof BoatItem || item instanceof MinecartItem
                || item instanceof HangingEntityItem || item instanceof GameMasterBlockItem || item instanceof DebugStickItem
                || item == Items.ELYTRA || item == Items.FIREWORK_ROCKET;
    }

    private static boolean bloqueado(Player player, ItemStack stack) {
        return player instanceof ServerPlayer p && Partida.jugando(p) && prohibido(stack.getItem());
    }

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> comandos(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(Partida::tick);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> Partida.reiniciar());
        ServerLifecycleEvents.SERVER_STOPPING.register(Partida::cancelar);

        // Sin PvP activo los jugadores no se hacen dano entre ellos
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer && source.getEntity() instanceof ServerPlayer attacker
                        && attacker != entity && !Partida.pvp));
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer p && Partida.eliminar(p, source.getEntity())));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Partida.entra(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Partida.sale(handler.player));

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) ->
                !(player instanceof ServerPlayer p && Partida.jugando(p)));
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                bloqueado(player, player.getItemInHand(hand)) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            ItemStack stack = player.getItemInHand(hand);
            return bloqueado(player, stack) ? InteractionResultHolder.fail(stack) : InteractionResultHolder.pass(stack);
        });
    }

    private static void comandos(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("pvp").requires(s -> s.hasPermission(2))
                .then(Commands.literal("activar").executes(c -> { Partida.activar(c.getSource().getServer()); return 1; }))
                .then(Commands.literal("desactivar").executes(c -> { Partida.desactivar(c.getSource().getServer()); return 1; }))
                .then(Commands.literal("iniciar").executes(c -> Partida.iniciar(c.getSource())))
                .then(Commands.literal("cancelar").executes(c -> { Partida.cancelar(c.getSource().getServer()); return 1; })));
    }
}
