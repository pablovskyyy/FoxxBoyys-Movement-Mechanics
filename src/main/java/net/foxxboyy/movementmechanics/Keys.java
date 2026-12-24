package net.foxxboyy.movementmechanics;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Properties;

import com.mojang.blaze3d.platform.InputConstants;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class Keys {
    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.foxxboyysmovementmechanics.toggle",
            GLFW.GLFW_KEY_K,
            "key.categories.foxxboyysmovementmechanics");

    public static final KeyMapping COVER = new KeyMapping(
            "key.foxxboyysmovementmechanics.cover",
            GLFW.GLFW_KEY_V,
            "key.categories.foxxboyysmovementmechanics");

    static final KeyMapping PRONE = new KeyMapping(
            "key.foxxboyysmovementmechanics.prone",
            InputConstants.KEY_Z,
            "key.categories.foxxboyysmovementmechanics");

    static final KeyMapping EMOTE = new KeyMapping(
            "key.foxxboyysmovementmechanics.emote",
            InputConstants.KEY_B,
            "key.categories.foxxboyysmovementmechanics");

    static final KeyMapping STAB = new KeyMapping(
            "key.foxxboyysmovementmechanics.stab",
            InputConstants.KEY_F,
            "key.categories.foxxboyysmovementmechanics");

    @EventBusSubscriber(modid = "foxxboyysmovementmechanics", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE);
            event.register(COVER);
            event.register(PRONE);
            event.register(EMOTE);
            event.register(STAB);
        }
    }

    private static final String OWN = "own";

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("foxxboyys-keybinds.properties");

    private static Properties saved;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean inWorld = mc.level != null && Config.SPEC.isLoaded() && ClientConfig.PRESET_KEYBINDS.get();
        boolean swap = inWorld && mc.player != null && SlideClient.isEnabled()
                && !mc.player.getAbilities().flying;

        String wanted = swap ? Config.mode().key + "-swapped" : OWN;

        if (saved == null) {
            load();
        }
        String active = saved.getProperty("active", OWN);
        if (wanted.equals(active)) {
            return;
        }

        KeyMapping crouch = mc.options.keyShift;
        KeyMapping sprint = mc.options.keySprint;

        saved.setProperty(active + ".crouch", crouch.saveString());
        saved.setProperty(active + ".sprint", sprint.saveString());

        String ownCrouch = saved.getProperty(OWN + ".crouch", crouch.saveString());
        String ownSprint = saved.getProperty(OWN + ".sprint", sprint.saveString());
        bind(crouch, saved.getProperty(wanted + ".crouch", swap ? ownSprint : ownCrouch));
        bind(sprint, saved.getProperty(wanted + ".sprint", swap ? ownCrouch : ownSprint));
        KeyMapping.resetMapping();

        crouch.setDown(false);
        sprint.setDown(false);
        if (mc.screen == null) {
            KeyMapping.setAll();
        }

        saved.setProperty("active", wanted);

        store();
        mc.options.save();
    }

    private static void bind(KeyMapping mapping, String key) {
        mapping.setKey(InputConstants.getKey(key));
    }

    private static void load() {
        saved = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            saved.load(reader);
        } catch (NoSuchFileException e) {
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.warn("Couldn't read {}", FILE, e);
        }
    }

    private static void store() {
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            saved.store(writer, "Keys used by each movement preset");
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.warn("Couldn't save {}", FILE, e);
        }
    }
}
