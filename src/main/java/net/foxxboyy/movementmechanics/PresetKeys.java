package net.foxxboyy.movementmechanics;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Properties;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Gives each preset the crouch and sprint keys of its game. Rebinding a key while a preset
 * is active is remembered for that preset, and your own keys come back when you leave.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class PresetKeys {

    /** Name under which the player's own bindings are kept. */
    private static final String OWN = "own";

    private static final String SHIFT = "key.keyboard.left.shift";
    private static final String CONTROL = "key.keyboard.left.control";

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("foxxboyys-keybinds.properties");

    private static Properties saved;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean inWorld = mc.level != null && Config.SPEC.isLoaded() && ClientConfig.PRESET_KEYBINDS.get();
        String wanted = inWorld ? Config.mode().key : OWN;

        if (saved == null) {
            load();
        }
        String active = saved.getProperty("active", OWN);
        if (wanted.equals(active)) {
            return;
        }

        KeyMapping crouch = mc.options.keyShift;
        KeyMapping sprint = mc.options.keySprint;

        // Keep whatever is bound now, so changes made in the controls screen aren't lost
        saved.setProperty(active + ".crouch", crouch.saveString());
        saved.setProperty(active + ".sprint", sprint.saveString());

        bind(crouch, saved.getProperty(wanted + ".crouch", defaultCrouch(wanted)));
        bind(sprint, saved.getProperty(wanted + ".sprint", defaultSprint(wanted)));
        KeyMapping.resetMapping();

        saved.setProperty("active", wanted);
        // Written first: after a crash this file still knows which keys are the player's own
        store();
        mc.options.save();
    }

    private static boolean karlsonLayout(String preset) {
        return preset.equals(MovementMode.KARLSON.key) || preset.startsWith("custom");
    }

    // Karlson crouches with Shift. Battlefield 1, Titanfall 2, TF2 and CS2 crouch with Ctrl
    private static String defaultCrouch(String preset) {
        return karlsonLayout(preset) ? SHIFT : CONTROL;
    }

    private static String defaultSprint(String preset) {
        return karlsonLayout(preset) ? CONTROL : SHIFT;
    }

    private static void bind(KeyMapping mapping, String key) {
        mapping.setKey(InputConstants.getKey(key));
    }

    private static void load() {
        saved = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            saved.load(reader);
        } catch (NoSuchFileException e) {
            // First launch: nothing saved yet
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
