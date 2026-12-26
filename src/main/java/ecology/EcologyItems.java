package ecology;

import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/** Baits. Which animal follows which bait is not decided here but in the species files. */
public final class EcologyItems {
	public static final Item FEED_BAG = item("feed_bag");
	/** A feed bag filled with what the animal eats, ground or threshed. */
	public static final List<Item> BAITS = Stream.of("muskox", "cow", "sheep", "pig", "chicken", "horse").map(a -> item(a + "_bait")).toList();

	private EcologyItems() {
	}

	private static Item item(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Ecology.id(name));
		Component hint = Component.translatable("item.ecology." + name + ".hint");
		return Registry.register(BuiltInRegistries.ITEM, key,
				new Item(new Item.Properties().setId(key).component(DataComponents.LORE, new ItemLore(List.of(hint)))));
	}

	public static void register() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Ecology.id("baits"), FabricCreativeModeTab.builder()
				.title(Component.translatable("itemGroup.ecology.baits"))
				.icon(() -> new ItemStack(BAITS.getFirst()))
				.displayItems((parameters, output) -> {
					output.accept(FEED_BAG);
					BAITS.forEach(output::accept);
				})
				.build());
	}
}
