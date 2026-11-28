package me.josema.horror.systems;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.utils.LocationUtils;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Reproduce sonidos solo para el jugador afectado (Player#playSound),
 * nunca para todo el servidor. Aplica volumen maestro y cooldown entre sonidos.
 *
 * Los sonidos configurables se indican por su clave ("minecraft:block.wooden_door.open"),
 * así funcionan igual en cualquier versión y se pueden cambiar sin recompilar.
 */
public final class AmbientSystem {

    private final Main plugin;
    private double master;
    private long minGapMillis;

    public AmbientSystem(Main plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        master = plugin.getConfig().getDouble("sound.master-volume", 0.6);
        minGapMillis = (long) (plugin.getConfig().getDouble("sound.min-seconds-between-sounds", 4) * 1000);
    }

    /** Sonido posicional solo para este jugador. Sin cooldown (lo usan las secuencias). */
    public void play(Player p, Location at, Sound sound, SoundCategory category, double volume, float pitch) {
        p.playSound(at, sound, category, vol(volume), pitch);
    }

    /** Igual, por clave de sonido. Una clave vacía no suena (permite desactivar sonidos en config). */
    public void play(Player p, Location at, String soundKey, SoundCategory category, double volume, float pitch) {
        if (soundKey == null || soundKey.isBlank()) return;
        p.playSound(at, soundKey, category, vol(volume), pitch);
    }

    private float vol(double volume) {
        return (float) Math.max(0.0, Math.min(2.0, volume * master));
    }

    /** true si ha pasado el tiempo mínimo desde el último sonido a este jugador. */
    public boolean isSoundReady(PlayerData d) {
        return System.currentTimeMillis() - d.lastSoundMillis >= minGapMillis;
    }

    public void markSound(PlayerData d) {
        d.lastSoundMillis = System.currentTimeMillis();
    }

    /** Un sonido ambiental extraño y poco reconocible. Devuelve false si está en cooldown. */
    public boolean playWhisper(Player p, PlayerData d, double volume, boolean force) {
        if (!force && !isSoundReady(d)) return false;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location far = LocationUtils.around(p, 6, 12);

        switch (r.nextInt(5)) {
            case 0 -> play(p, far, Sound.AMBIENT_CAVE, SoundCategory.AMBIENT, volume, 0.6f + r.nextFloat() * 0.3f);
            case 1 -> play(p, LocationUtils.behind(p, 3), Sound.ENTITY_PLAYER_BREATH, SoundCategory.PLAYERS, volume * 0.6, 0.8f + r.nextFloat() * 0.2f);
            case 2 -> play(p, far, Sound.BLOCK_NOTE_BLOCK_BASS, SoundCategory.AMBIENT, volume * 0.35, 0.5f);
            case 3 -> play(p, far, Sound.BLOCK_STONE_BUTTON_CLICK_ON, SoundCategory.BLOCKS, volume * 0.7, 0.7f);
            default -> play(p, far, Sound.AMBIENT_CAVE, SoundCategory.AMBIENT, volume, 0.5f);
        }
        markSound(d);
        return true;
    }
}
