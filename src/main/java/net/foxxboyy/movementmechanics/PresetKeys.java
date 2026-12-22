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
 * Swaps the crouch and sprint keys while the movement mechanics are on. With the mechanics off,
 * while flying, or outside a world, your own keys from the Controls screen come back.
 * Rebinding a key while swapped is remembered separately for each preset.
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class PresetKeys {

    /** Name under which the player's own bindings are kept. */
    private static final String OWN = "own";

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("foxxboyys-keybinds.properties");

    private static Properties saved;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean inWorld = mc.level != null && Config.SPEC.isLoaded() && ClientConfig.PRESET_KEYBINDS.get();
        boolean swap = inWorld && mc.player != null && SlideClient.isEnabled()
                && !mc.player.getAbilities().flying;
        // "-swapped" keeps these apart from bindings saved by the older per-game layouts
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

        // Keep whatever is bound now, so changes made in the controls screen aren't lost
        saved.setProperty(active + ".crouch", crouch.saveString());
        saved.setProperty(active + ".sprint", sprint.saveString());

        // By default each action takes the key you have on the other one
        String ownCrouch = saved.getProperty(OWN + ".crouch", crouch.saveString());
        String ownSprint = saved.getProperty(OWN + ".sprint", sprint.saveString());
        bind(crouch, saved.getProperty(wanted + ".crouch", swap ? ownSprint : ownCrouch));
        bind(sprint, saved.getProperty(wanted + ".sprint", swap ? ownCrouch : ownSprint));
        KeyMapping.resetMapping();

        // A key held during the change (such as when you start flying) must not stay stuck
        crouch.setDown(false);
        sprint.setDown(false);
        if (mc.screen == null) {
            KeyMapping.setAll();
        }

        saved.setProperty("active", wanted);
        // Written first: after a crash this file still knows which keys are the player's own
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
