package com.pvpevento;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ServerScoreboard;

/** Todo el estado de la partida. */
public class Partida {
    private enum Fase { NADA, CUENTA, PELEA, PREMIOS }

    private static final int CUENTA = 20 * 10, PELEA = 20 * 60 * 5, PREMIOS = 20 * 30;

    public static boolean pvp;
    private static Fase fase = Fase.NADA;
    private static int ticks;
    private static int avisoInicio;

    private record Guardado(GameType modo, List<ItemStack> objetos) { }
    private record Bloque(ServerLevel level, BlockPos pos, BlockState antes) { }

    private static final Map<UUID, Guardado> guardados = new HashMap<>();
    private static final Set<UUID> vivos = new LinkedHashSet<>();
    private static final List<UUID> eliminados = new ArrayList<>();
    private static final Map<UUID, String> nombres = new HashMap<>();
    private static final Map<UUID, Integer> kills = new HashMap<>();
    private static final List<Bloque> puestos = new ArrayList<>();
    private static final List<Bloque> podio = new ArrayList<>();
    private static final List<ServerBossEvent> barras = new ArrayList<>();
    private static UUID ganador;

    public static void reiniciar() {
        pvp = false;
        fase = Fase.NADA;
        avisoInicio = 0;
        guardados.clear();
        limpiarListas();
        quitarBarras();
    }

    private static void limpiarListas() {
        vivos.clear();
        eliminados.clear();
        nombres.clear();
        kills.clear();
        ganador = null;
    }

    public static boolean jugando(ServerPlayer p) {
        return (fase == Fase.CUENTA || fase == Fase.PELEA) && vivos.contains(p.getUUID());
    }

    /** Recuerda un yunque o mesa puesto en la partida para quitarlo al final. */
    public static void anotar(ServerLevel level, BlockPos pos) {
        puestos.add(new Bloque(level, pos.immutable(), level.getBlockState(pos)));
    }

    // ---------- comandos ----------

    public static void activar(MinecraftServer server) {
        pvp = true;
        titulo(server, "§a§lPVP ACTIVADO", "§f¡Ya se pueden golpear!");
        chat(server, "§a§l[PVP] §fEl PvP se activó. §cSe pueden golpear.");
        sonido(server, SoundEvents.NOTE_BLOCK_PLING.value(), 1f);
        avisoInicio = 60;
    }

    public static void desactivar(MinecraftServer server) {
        pvp = false;
        avisoInicio = 0;
        titulo(server, "§c§lPVP DESACTIVADO", "§fNo pueden pegarse");
        chat(server, "§c§l[PVP] §fSe desactivó el PvP. No pueden pegarse.");
        sonido(server, SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f);
    }

    public static int iniciar(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        List<ServerPlayer> jugadores = server.getPlayerList().getPlayers();
        if (fase != Fase.NADA) {
            source.sendFailure(Component.literal("Ya hay una partida. Usa /pvp cancelar"));
            return 0;
        }
        if (jugadores.size() < 2) {
            source.sendFailure(Component.literal("Se necesitan al menos 2 jugadores"));
            return 0;
        }
        limpiarListas();
        pvp = false;
        avisoInicio = 0;
        fase = Fase.CUENTA;
        ticks = CUENTA;
        for (ServerPlayer p : jugadores) {
            List<ItemStack> copia = new ArrayList<>();
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) copia.add(p.getInventory().getItem(i).copy());
            guardados.put(p.getUUID(), new Guardado(p.gameMode.getGameModeForPlayer(), copia));
            vivos.add(p.getUUID());
            nombres.put(p.getUUID(), p.getScoreboardName());
            p.getInventory().clearContent();
            p.removeAllEffects();
            p.setGameMode(GameType.CREATIVE);
            vulnerable(p);
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
        }
        chat(server, "§6§l========== EVENTO PVP ==========");
        chat(server, "§e► Tienen creativo para equiparse. §fNo pueden volar ni romper bloques.");
        chat(server, "§e► Solo pueden poner: §fyunque, mesa de encantamientos y mesa de herrería.");
        chat(server, "§e► Duración: §f5 minutos. §eSi mueres quedas como espectador.");
        chat(server, "§c§l► ¡Gana el último en pie! Prepárense...");
        chat(server, "§6§l================================");
        titulo(server, "§6§lEVENTO PVP", "§f¡Prepárense! Empieza en 10 segundos");
        barra(server, "§ePreparación", BossEvent.BossBarColor.YELLOW);
        return 1;
    }

    public static void cancelar(MinecraftServer server) {
        if (fase == Fase.NADA) return;
        if (fase != Fase.PREMIOS) restaurarTodos(server);
        limpiarEscenario(server);
        fase = Fase.NADA;
        pvp = false;
        chat(server, "§c§l[PVP] §fLa partida terminó. PvP desactivado.");
    }

    // ---------- bucle ----------

    public static void tick(MinecraftServer server) {
        if (avisoInicio > 0 && --avisoInicio == 0) {
            titulo(server, "§c§l¡INICIA EL PVP!", "§fMucha suerte a todos");
            chat(server, "§c§l¡¡INICIA EL PVP!!");
            sonido(server, SoundEvents.ENDER_DRAGON_GROWL, 1f);
        }
        if (fase == Fase.NADA) return;
        ticks--;
        for (ServerBossEvent barra : barras) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) barra.addPlayer(p);
        }
        if (fase == Fase.PREMIOS) {
            premios(server);
            if (ticks <= 0) {
                limpiarEscenario(server);
                fase = Fase.NADA;
                chat(server, "§a§l[PVP] §f¡Gracias por jugar! GGS");
            }
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!vivos.contains(p.getUUID())) continue;
            vulnerable(p);
            if (p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        }
        int segundos = (ticks + 19) / 20;
        ServerBossEvent barra = barras.get(0);
        if (fase == Fase.CUENTA) {
            barra.setName(Component.literal("§e§lEl PvP empieza en " + segundos + "s"));
            barra.setProgress(ticks / (float) CUENTA);
            if (ticks > 0 && ticks <= 100 && ticks % 20 == 0) {
                titulo(server, "§e§l" + segundos, "§fPrepárense");
                sonido(server, SoundEvents.NOTE_BLOCK_HAT.value(), 1.2f);
            }
            if (ticks <= 0) {
                fase = Fase.PELEA;
                ticks = PELEA;
                pvp = true;
                barra.setColor(BossEvent.BossBarColor.RED);
                titulo(server, "§c§l¡INICIA EL PVP!", "§fSe pueden golpear");
                chat(server, "§a§l[PVP] §fEl PvP se activó, se pueden golpear.");
                chat(server, "§c§l¡¡INICIA EL PVP!! §f¡Peleen!");
                sonido(server, SoundEvents.ENDER_DRAGON_GROWL, 1f);
            }
            return;
        }
        barra.setName(Component.literal(String.format("§c§lPVP §f%d:%02d §7| §eQuedan %d",
                segundos / 60, segundos % 60, vivos.size())));
        barra.setProgress(Math.max(0f, ticks / (float) PELEA));
        if (ticks > 0 && ticks % (20 * 60) == 0) {
            chat(server, "§e§l[PVP] §fQuedan " + ticks / 1200 + " minuto(s). ¡Sigan peleando!");
            sonido(server, SoundEvents.NOTE_BLOCK_PLING.value(), 1f);
        }
        if (ticks == 600) titulo(server, "§c§l30 SEGUNDOS", "§f¡Se acaba el tiempo!");
        if (ticks > 0 && ticks <= 200 && ticks % 20 == 0) {
            chat(server, "§c§l[PVP] §f" + segundos + "...");
            sonido(server, SoundEvents.NOTE_BLOCK_HAT.value(), 1.5f);
        }
        if (ticks <= 0 || vivos.size() <= 1) terminar(server);
    }

    /** Creativo pero se les puede pegar y no pueden volar. */
    private static void vulnerable(ServerPlayer p) {
        var a = p.getAbilities();
        if (a.invulnerable || a.mayfly || a.flying) {
            a.invulnerable = false;
            a.mayfly = false;
            a.flying = false;
            p.onUpdateAbilities();
        }
    }

    // ---------- muertes y conexiones ----------

    /** Devuelve true si el jugador queda eliminado en vez de morir. */
    public static boolean eliminar(ServerPlayer p, Entity atacante) {
        if (!jugando(p)) return false;
        if (atacante instanceof ServerPlayer k && k != p) kills.merge(k.getUUID(), 1, Integer::sum);
        vivos.remove(p.getUUID());
        eliminados.add(p.getUUID());
        p.getInventory().clearContent();
        p.setHealth(p.getMaxHealth());
        p.clearFire();
        p.setGameMode(GameType.SPECTATOR);
        titulo(p, "§c§lELIMINADO", "§fAhora eres espectador");
        MinecraftServer server = p.getServer();
        chat(server, "§c☠ §f" + p.getScoreboardName() + " fue eliminado"
                + (atacante instanceof ServerPlayer k && k != p ? " por §e" + k.getScoreboardName() : "")
                + "§f. §eQuedan " + vivos.size());
        sonido(server, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.4f);
        return true;
    }

    public static void entra(ServerPlayer p) {
        if (fase == Fase.CUENTA || fase == Fase.PELEA) {
            guardados.putIfAbsent(p.getUUID(), new Guardado(p.gameMode.getGameModeForPlayer(), null));
            p.setGameMode(GameType.SPECTATOR);
            p.sendSystemMessage(Component.literal("§eHay una partida en curso: miras como espectador."));
        } else {
            p.sendSystemMessage(Component.literal(pvp ? "§a[PVP] El PvP está activado." : "§c[PVP] El PvP está desactivado."));
        }
    }

    public static void sale(ServerPlayer p) {
        if (fase != Fase.CUENTA && fase != Fase.PELEA) return;
        if (vivos.remove(p.getUUID())) {
            eliminados.add(p.getUUID());
            chat(p.getServer(), "§c☠ §f" + p.getScoreboardName() + " se desconectó. §eQuedan " + vivos.size());
        }
        restaurar(p);
    }

    private static void restaurar(ServerPlayer p) {
        Guardado g = guardados.remove(p.getUUID());
        if (g == null) return;
        p.setGameMode(g.modo());
        p.removeAllEffects();
        if (g.objetos() != null) {
            p.getInventory().clearContent();
            for (int i = 0; i < g.objetos().size(); i++) p.getInventory().setItem(i, g.objetos().get(i));
        }
        p.setHealth(p.getMaxHealth());
    }

    private static void restaurarTodos(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) restaurar(p);
    }

    // ---------- final ----------

    private static void terminar(MinecraftServer server) {
        // Si se acaba el tiempo gana quien mas mato y, si empatan, quien mas vida tenga
        List<ServerPlayer> quedan = new ArrayList<>();
        for (UUID id : vivos) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) quedan.add(p);
        }
        quedan.sort(Comparator.<ServerPlayer>comparingInt(p -> kills.getOrDefault(p.getUUID(), 0))
                .thenComparingDouble(ServerPlayer::getHealth).reversed());
        List<UUID> tabla = new ArrayList<>();
        quedan.forEach(p -> tabla.add(p.getUUID()));
        for (int i = eliminados.size() - 1; i >= 0; i--) tabla.add(eliminados.get(i));

        pvp = false;
        fase = Fase.PREMIOS;
        ticks = PREMIOS;
        ganador = tabla.isEmpty() ? null : tabla.get(0);
        ServerPlayer campeon = ganador == null ? null : server.getPlayerList().getPlayer(ganador);
        ServerLevel level = campeon != null ? campeon.serverLevel() : null;
        BlockPos base = campeon != null ? campeon.blockPosition() : null;
        float yaw = campeon != null ? campeon.getYRot() : 0f;
        restaurarTodos(server);

        quitarBarras();
        String[] puestosTexto = {"§b§l◆ TOP 1 DIAMANTE: §f", "§6§l◆ TOP 2 ORO: §f", "§7§l◆ TOP 3 HIERRO: §f"};
        BossEvent.BossBarColor[] colores = {BossEvent.BossBarColor.BLUE, BossEvent.BossBarColor.YELLOW, BossEvent.BossBarColor.WHITE};
        chat(server, "§6§l========== RESULTADOS ==========");
        for (int i = 0; i < Math.min(3, tabla.size()); i++) {
            String linea = puestosTexto[i] + nombres.get(tabla.get(i));
            barra(server, linea, colores[i]);
            chat(server, linea);
        }
        chat(server, "§6§l================================");
        if (ganador != null) {
            titulo(server, "§e§lGANADOR " + nombres.get(ganador), "§a§lGGS");
            chat(server, "§e§l★ GANADOR " + nombres.get(ganador) + " ★ §a§lGGS");
        }
        chat(server, "§c§l[PVP] §fEl PvP se desactivó.");
        sonido(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f);

        if (level != null) montarPodio(server, level, base, yaw, tabla);
        if (campeon != null) coronar(server, campeon);
    }

    /** El podio sale donde quedo el ganador: diamante en medio, oro y hierro a los lados. */
    private static void montarPodio(MinecraftServer server, ServerLevel level, BlockPos base, float yaw, List<UUID> tabla) {
        var lado = net.minecraft.core.Direction.fromYRot(yaw).getClockWise();
        int[] altura = {3, 2, 1};
        int[] offset = {0, -1, 1};
        Block[] bloques = {Blocks.DIAMOND_BLOCK, Blocks.GOLD_BLOCK, Blocks.IRON_BLOCK};
        for (int i = 0; i < Math.min(3, tabla.size()); i++) {
            BlockPos columna = base.relative(lado, offset[i]);
            for (int y = 0; y < altura[i]; y++) {
                BlockPos pos = columna.above(y);
                if (!level.getBlockState(pos).canBeReplaced()) continue;
                podio.add(new Bloque(level, pos, level.getBlockState(pos)));
                level.setBlockAndUpdate(pos, bloques[i].defaultBlockState());
            }
            ServerPlayer p = server.getPlayerList().getPlayer(tabla.get(i));
            if (p != null) {
                p.teleportTo(level, columna.getX() + 0.5, columna.getY() + altura[i], columna.getZ() + 0.5, yaw, 0f);
            }
        }
    }

    private static void coronar(MinecraftServer server, ServerPlayer p) {
        ItemStack casco = p.getItemBySlot(EquipmentSlot.HEAD).copy();
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(PvpEvento.CORONA));
        if (!casco.isEmpty() && !casco.is(PvpEvento.CORONA) && !p.getInventory().add(casco)) p.drop(casco, false);
        ServerScoreboard tablero = server.getScoreboard();
        PlayerTeam equipo = tablero.getPlayerTeam("pvp_ganador");
        if (equipo == null) equipo = tablero.addPlayerTeam("pvp_ganador");
        equipo.setColor(ChatFormatting.YELLOW);
        tablero.addPlayerToTeam(p.getScoreboardName(), equipo);
        p.addEffect(new MobEffectInstance(MobEffects.GLOWING, PREMIOS, 0, false, false));
    }

    private static void premios(MinecraftServer server) {
        if (ganador == null || ticks % 10 != 0) return;
        ServerPlayer p = server.getPlayerList().getPlayer(ganador);
        if (p != null) {
            p.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 2.3, p.getZ(),
                    20, 0.5, 0.4, 0.5, 0.2);
        }
    }

    private static void limpiarEscenario(MinecraftServer server) {
        for (Bloque b : podio) b.level().setBlockAndUpdate(b.pos(), b.antes());
        podio.clear();
        for (Bloque b : puestos) {
            if (PvpEvento.permitido(b.level().getBlockState(b.pos()).getBlock())) {
                b.level().setBlockAndUpdate(b.pos(), Blocks.AIR.defaultBlockState());
            }
        }
        puestos.clear();
        PlayerTeam equipo = server.getScoreboard().getPlayerTeam("pvp_ganador");
        if (equipo != null) server.getScoreboard().removePlayerTeam(equipo);
        quitarBarras();
    }

    // ---------- ayudas ----------

    private static void barra(MinecraftServer server, String texto, BossEvent.BossBarColor color) {
        ServerBossEvent barra = new ServerBossEvent(Component.literal(texto), color, BossEvent.BossBarOverlay.PROGRESS);
        server.getPlayerList().getPlayers().forEach(barra::addPlayer);
        barras.add(barra);
    }

    private static void quitarBarras() {
        barras.forEach(ServerBossEvent::removeAllPlayers);
        barras.clear();
    }

    private static void chat(MinecraftServer server, String texto) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(texto), false);
    }

    private static void titulo(MinecraftServer server, String grande, String pequeno) {
        server.getPlayerList().getPlayers().forEach(p -> titulo(p, grande, pequeno));
    }

    private static void titulo(ServerPlayer p, String grande, String pequeno) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(pequeno)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(grande)));
    }

    private static void sonido(MinecraftServer server, SoundEvent sonido, float tono) {
        server.getPlayerList().getPlayers().forEach(p -> p.playNotifySound(sonido, SoundSource.PLAYERS, 1f, tono));
    }
}
