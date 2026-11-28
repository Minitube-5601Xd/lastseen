package me.josema.horror.puppet;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerTextures;

import java.util.Locale;

/**
 * Apariencias para los maniquíes (Mannequin, MC 1.21.9+). Todas usan API soportada de Paper,
 * sin paquetes ni NMS:
 *
 *  - texture: una textura que YA existe en el cliente (assets vanilla). Ej. "block/black_concrete"
 *             pinta todo el cuerpo de negro: la silueta del Observador, sin resource pack.
 *  - name:    solo un nombre; el CLIENTE de cada jugador descarga la skin de Mojang de esa cuenta.
 *  - value:   propiedad "textures" en base64 (la de cualquier skin subida a Mojang).
 *  - player:  copia exacta del perfil de un jugador conectado (skin incluida).
 */
public final class Skins {

    private Skins() {}

    public static ResolvableProfile texture(String textureKey, boolean slim) {
        Key key = Key.key(textureKey);
        PlayerTextures.SkinModel model = slim ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC;
        return ResolvableProfile.resolvableProfile()
                .skinPatch(b -> b.body(key).model(model))
                .build();
    }

    public static ResolvableProfile byName(String name) {
        String clean = name.length() > 16 ? name.substring(0, 16) : name;
        return ResolvableProfile.resolvableProfile().name(clean.replace(' ', '_')).build();
    }

    public static ResolvableProfile value(String name, String value, String signature) {
        ResolvableProfile.Builder b = ResolvableProfile.resolvableProfile();
        if (name != null && !name.isBlank()) b.name(name.length() > 16 ? name.substring(0, 16) : name);
        b.addProperty(new ProfileProperty("textures", value,
                signature == null || signature.isBlank() ? null : signature));
        return b.build();
    }

    public static ResolvableProfile copyOf(Player p) {
        return ResolvableProfile.resolvableProfile(p.getPlayerProfile());
    }

    /**
     * Lee una sección "skin" de la config:
     * <pre>
     * skin:
     *   mode: texture | name | value
     *   texture: block/black_concrete
     *   slim: false
     *   name: THEPROOFERIA
     *   value: ""      # base64 de la propiedad textures
     *   signature: ""
     * </pre>
     */
    public static ResolvableProfile fromConfig(ConfigurationSection s, String defTexture, String defName) {
        String mode = s == null ? "texture" : s.getString("mode", defName != null ? "name" : "texture").toLowerCase(Locale.ROOT);
        boolean slim = s != null && s.getBoolean("slim", false);
        String texture = s == null ? defTexture : s.getString("texture", defTexture);
        String name = s == null ? defName : s.getString("name", defName);
        switch (mode) {
            case "name" -> {
                if (name != null && !name.isBlank()) return byName(name);
            }
            case "value" -> {
                String v = s.getString("value", "");
                if (!v.isBlank()) return value(name, v, s.getString("signature", ""));
            }
            default -> { }
        }
        return texture(texture == null || texture.isBlank() ? "entity/player/wide/steve" : texture, slim);
    }
}
