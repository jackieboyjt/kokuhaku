package com.kokuhaku.item;

import com.kokuhaku.Kokuhaku;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * Things only seen out in the hamlets: the birds (drawn as item displays, a few boxes each, perched and in flight) and
 * the broom the priest and the shrine keeper sweep with. Nobody's meant to carry any of them.
 */
public final class CountryItems {
    public static final Item CROW = register("crow"), CROW_FLYING = register("crow_flying");
    public static final Item HERON = register("heron"), HERON_FEEDING = register("heron_feeding");
    public static final Item GULL = register("gull"), GULL_FLYING = register("gull_flying");
    public static final Item BROOM = register("broom");

    private CountryItems() {
    }

    private static Item register(String name) {
        return Registry.register(Registries.ITEM, new Identifier(Kokuhaku.MOD_ID, name), new Item(new Item.Settings().maxCount(1)));
    }

    /** Forces the class to load so the items register during mod init. */
    public static void init() {
    }
}
