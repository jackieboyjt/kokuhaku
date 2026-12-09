package com.kokuhaku.client;

import com.kokuhaku.Kokuhaku;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The shaders switch on the title screen: Low, Medium and High are Complementary at its own profiles of those names,
 * Realistic is Photon, and Off is none. The launchers fetch both packs; this tells Iris which to use, writes the
 * profile's settings into the pack's options file, and has Iris reload there and then. Iris is reached by reflection,
 * so the game runs the same without it, and the switch just isn't shown.
 */
public final class Shaders {
    /** What the switch says, the pack's file in the shaderpacks folder (null is shaders off), and its profile, if any. */
    public record Choice(String label, String file, String profile) {
    }

    private static final String COMPLEMENTARY = "ComplementaryUnbound_r5.9.3.zip", PHOTON = "photon_v1.4.zip";
    private static final Choice[] CHOICES = {
            new Choice("Low", COMPLEMENTARY, "low"),
            new Choice("Medium", COMPLEMENTARY, "medium"),
            new Choice("High", COMPLEMENTARY, "high"),
            new Choice("Realistic", PHOTON, null),
            new Choice("Off", null, null),
    };
    /** Which of Complementary's three was picked last, since Iris only knows the pack. */
    private static final String PICKED = "kokuhaku-shaders.txt";

    private static Path packs() {
        return FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
    }

    private static String picked() {
        try {
            Path f = FabricLoader.getInstance().getConfigDir().resolve(PICKED);
            return Files.exists(f) ? Files.readString(f).trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private Shaders() {
    }

    private static Class<?> iris() throws ClassNotFoundException {
        return Class.forName("net.irisshaders.iris.Iris");
    }

    private static Object config() throws Exception {
        return iris().getMethod("getIrisConfig").invoke(null);
    }

    private static java.lang.invoke.MethodHandle packInUse;
    private static Object irisApi;
    private static boolean lookedForIris;

    /**
     * Whether a shader pack is drawing the world right now. A pack lights everyone itself, with real shadows, and
     * wants the models' own normals to do it, so the game's own shading of characters stands aside while one is on.
     */
    public static boolean packInUse() {
        if (!lookedForIris) {
            lookedForIris = true;
            if (FabricLoader.getInstance().isModLoaded("iris")) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    irisApi = api.getMethod("getInstance").invoke(null);
                    packInUse = java.lang.invoke.MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", java.lang.invoke.MethodType.methodType(boolean.class));
                } catch (Throwable t) {
                    packInUse = null;
                }
            }
        }
        if (packInUse == null) return false;
        try {
            return (boolean) packInUse.invoke(irisApi);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean available() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return false;
        try {
            config();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The packs there are files for, and off. */
    public static List<Choice> choices() {
        List<Choice> out = new ArrayList<>();
        for (Choice c : CHOICES) if (c.file() == null || Files.exists(packs().resolve(c.file()))) out.add(c);
        return out;
    }

    /** Whichever is on now: off if shaders are, or the pack Iris is set to (by name, if it's one of ours). */
    public static Choice current() {
        try {
            Object config = config();
            boolean on = (boolean) config.getClass().getMethod("areShadersEnabled").invoke(config);
            if (!on) return CHOICES[CHOICES.length - 1];
            @SuppressWarnings("unchecked")
            java.util.Optional<String> name = (java.util.Optional<String>) config.getClass().getMethod("getShaderPackName").invoke(config);
            if (name.isPresent() && name.get().equals(COMPLEMENTARY)) {
                String was = picked();
                for (Choice c : CHOICES) if (c.label().equals(was) && COMPLEMENTARY.equals(c.file())) return c;
                return CHOICES[1];
            }
            for (Choice c : CHOICES) if (c.file() != null && name.isPresent() && name.get().equals(c.file())) return c;
            return new Choice(name.orElse("Custom"), name.orElse(null), null);
        } catch (Throwable t) {
            return CHOICES[CHOICES.length - 1];
        }
    }

    /** The next one round from whichever is on, switched to. */
    public static Choice next() {
        List<Choice> all = choices();
        Choice now = current();
        int at = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).label().equals(now.label())) at = i;
        Choice to = all.get((at + 1) % all.size());
        use(to);
        return current();
    }

    private static void use(Choice c) {
        try {
            Object config = config();
            Class<?> k = config.getClass();
            iris().getMethod("clearShaderPackOptionQueue").invoke(null);
            if (c.profile() != null) {
                java.util.Properties set = profile(c.file(), c.profile());
                if (set != null) iris().getMethod("queueShaderPackOptionsFromProperties", java.util.Properties.class).invoke(null, set);
            }
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve(PICKED), c.label());
            if (c.file() != null) k.getMethod("setShaderPackName", String.class).invoke(config, c.file());
            k.getMethod("setShadersEnabled", boolean.class).invoke(config, c.file() != null);
            k.getMethod("save").invoke(config);
            Method reload = iris().getMethod("reload");
            reload.invoke(null);
            Kokuhaku.LOG.info("Shaders: {}", c.label());
        } catch (Throwable t) {
            Kokuhaku.LOG.warn("Couldn't switch the shaders to {}", c.label(), t);
        }
    }

    /**
     * One of the pack's own profiles, as the settings it makes: each option the profile names, as the profile has it.
     * Iris is given them as if they'd been set in its shader menu, so they're applied on the reload and kept.
     */
    private static java.util.Properties profile(String file, String profile) throws Exception {
        String line = null;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(packs().resolve(file).toFile())) {
            var entry = zip.getEntry("shaders/shaders.properties");
            if (entry == null) return null;
            for (String l : new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                // Packs write their profiles' names either way round: Complementary's are PROFILE.LOW and so on.
                String bare = l.replace(" ", "").replace("\t", "");
                if (bare.toLowerCase(java.util.Locale.ROOT).startsWith("profile." + profile.toLowerCase(java.util.Locale.ROOT) + "=")) line = l.substring(l.indexOf('=') + 1);
            }
        }
        if (line == null) return null;
        java.util.Properties set = new java.util.Properties();
        for (String token : line.trim().split("\\s+")) {
            if (token.isEmpty() || token.startsWith("profile.")) continue;
            if (token.contains("=")) set.setProperty(token.substring(0, token.indexOf('=')), token.substring(token.indexOf('=') + 1));
            else if (token.startsWith("!")) set.setProperty(token.substring(1), "false");
            else set.setProperty(token, "true");
        }
        return set;
    }
}
