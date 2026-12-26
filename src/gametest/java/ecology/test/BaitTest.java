package ecology.test;

import ecology.Ecology;
import ecology.EcologyItems;
import ecology.core.Point;
import ecology.herd.Herd;
import ecology.herd.Herds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

/** Every species: herds and ordinary animals follow their own bait and no other, and keep their looks when unloaded. */
@SuppressWarnings("UnstableApiUsage")
public class BaitTest extends GameTest {
	private static final int ANIMALS = 6;

	@Override
	void play() {
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			server = game.getServer();
			server.runCommand("gamemode creative @p");
			server.runCommand("time set noon");
			List<String> species = List.of("muskox", "cow", "sheep", "pig", "chicken", "horse");
			recipes();
			for (int i = 0; i < species.size(); i++) herdFollows(species.get(i), species.get((i + 1) % species.size()));
			for (String s : species) ordinaryAnimalsFollow(s);
			looksSurvive();
			groupsTogether();
			hold(null);
			context.runOnClient(mc -> mc.player.getInventory().clearContent());
			run(level -> {
				for (int i = 0; i < 6; i++) level.players().getFirst().getInventory().setItem(i, new ItemStack(EcologyItems.BAITS.get(i)));
			});
			context.waitTicks(20);
			context.getInput().pressKey(o -> o.keyInventory);
			context.waitTicks(20);
			context.takeScreenshot("baits");
		}
	}

	private void recipes() {
		Item wheat = Items.WHEAT, bag = EcologyItems.FEED_BAG, none = Items.AIR;
		craft("feed_bag", none, Items.STRING, none, Items.LEATHER, none, Items.LEATHER, none, Items.LEATHER, none);
		craft("muskox_bait", bag, Items.FERN, Items.SHORT_GRASS, Items.GLOW_LICHEN, Items.GLOW_LICHEN);
		craft("cow_bait", bag, wheat, wheat, wheat, wheat);
		craft("sheep_bait", bag, wheat, Items.SHORT_GRASS, wheat, Items.SHORT_GRASS);
		craft("pig_bait", bag, Items.CARROT, Items.POTATO, Items.POTATO, Items.BEETROOT);
		craft("chicken_bait", bag, Items.WHEAT_SEEDS, Items.WHEAT_SEEDS, Items.MELON_SEEDS, Items.WHEAT_SEEDS);
		craft("horse_bait", bag, wheat, wheat, Items.APPLE, Items.CARROT);
	}

	private void craft(String result, Item... grid) {
		List<ItemStack> stacks = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
		for (int i = 0; i < grid.length; i++) stacks.set(i, new ItemStack(grid[i]));
		String made = server.computeOnServer(s -> {
			CraftingInput input = CraftingInput.of(3, 3, stacks);
			return s.overworld().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, s.overworld())
					.map(r -> BuiltInRegistries.ITEM.getKey(r.value().assemble(input).getItem()).toString()).orElse("nothing");
		});
		if (!made.equals("ecology:" + result)) throw new AssertionError("recipe for " + result + " makes " + made);
		report("recipe works: %s", result);
	}

	private void herdFollows(String species, String other) {
		Point start = new Point(0.5, 0.5);
		teleport(start);
		hold(null);
		server.runCommand("execute positioned 0 0 0 run ecology spawn ecology:" + species + " " + ANIMALS);
		waitForHerd();
		jump(start.plus(20, 0), species);
		hold(other);
		fastSeconds(10);
		double ignored = distance(all(species));
		hold(species);
		fastSeconds(12);
		Point player = start.plus(20, 0);
		for (int i = 0; i < 4; i++) {
			player = player.plus(15, i % 2 == 0 ? 10 : -10);
			jump(player, species);
			fastSeconds(4);
			fastSeconds(8);
		}
		double followed = distance(all(species));
		if (species.equals("cow")) {
			run(level -> {
				var p = level.players().getFirst();
				Point c = herd(level).centre();
				p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(c.x(), -59, c.z()));
			});
			context.waitTicks(20);
			context.takeScreenshot("cows-follow-bait");
		}
		hold(null);
		Point camp = compute(Herd::centre);
		jump(player.plus(60, 0), species);
		fastSeconds(20);
		double stayed = compute(Herd::centre).distance(camp);
		double strayed = all(species).stream().mapToDouble(camp::distance).max().orElseThrow();
		report("%s herd: %.0f blocks away with the wrong bait, %.1f after following over 72 blocks, stays within %.0f of there", species,
				ignored, followed, strayed);
		int size = compute(Herd::size);
		if (ignored < 12) throw new AssertionError(species + " came to bait of " + other);
		if (followed > 9) throw new AssertionError(species + " did not follow");
		if (stayed > 1 || strayed > 40) throw new AssertionError(species + " did not stay");
		if (size != ANIMALS) throw new AssertionError("herd of " + size);
		clear();
	}

	private void ordinaryAnimalsFollow(String species) {
		String id = species.equals("muskox") ? "ecology:muskox" : "minecraft:" + species;
		teleport(new Point(18, 0));
		hold(null);
		for (int i = 0; i < 3; i++) server.runCommand("summon " + id + " 0 -60 " + i * 3);
		hold(species);
		fastSeconds(15);
		double near = distance(all(species));
		report("ordinary %s: %.1f blocks away after 15 s", species, near);
		if (near > 6) throw new AssertionError("ordinary " + species + " did not follow");
		clear();
	}

	/** Sheep of different colours must come back with the same colours. */
	private void looksSurvive() {
		teleport(new Point(0, 0));
		hold(null);
		server.runCommand("execute positioned 0 0 0 run ecology spawn ecology:sheep 6");
		waitForHerd();
		run(level -> {
			List<Animal> sheep = herd(level).animals();
			for (int i = 0; i < sheep.size(); i++) {
				((Sheep) sheep.get(i)).setColor(net.minecraft.world.item.DyeColor.byId(i));
				((Sheep) sheep.get(i)).setSheared(i == 0);
				sheep.get(i).setHealth(3 + i);
			}
		});
		List<String> before = looks();
		teleport(new Point(700, 300));
		long start = time();
		while (compute(Herd::isLoaded)) {
			context.waitTicks(5);
			if (time() - start > 600) throw new AssertionError("sheep stayed loaded");
		}
		teleport(new Point(0, 0));
		waitForHerd();
		report("sheep before and after: %s", looks());
		if (!looks().equals(before)) throw new AssertionError("sheep changed from " + before + " to " + looks());
		clear();
	}

	private List<String> looks() {
		return compute(h -> h.animals().stream().map(a -> ((Sheep) a).getColor() + " " + ((Sheep) a).isSheared() + " " + a.getHealth()).sorted().toList());
	}

	/** Ordinary cows that start far apart end up closer, but those behind a fence stay there. */
	private void groupsTogether() {
		teleport(new Point(0, 0));
		hold(null);
		for (int i = 0; i < 5; i++) server.runCommand("summon minecraft:cow " + (i * 11 - 22) + " -60 20");
		server.runCommand("fill 28 -60 18 34 -60 24 oak_fence");
		server.runCommand("fill 29 -60 19 33 -60 23 air");
		for (int i = 0; i < 2; i++) server.runCommand("summon minecraft:cow 31 -60 " + (20 + i));
		double before = spread(), after = 0;
		// they stroll about, so one look says little: the average of the last two minutes
		for (int i = 0; i < 12; i++) {
			fastSeconds(20);
			if (i >= 6) after += spread() / 6;
			report("    cows %s", String.valueOf(server.<List<String>, RuntimeException>computeOnServer(l -> animals(l.overworld()).stream().map(e -> "%d:%.0f,%.0f".formatted(e.getId(), e.getX(), e.getZ())).toList())));
		}
		long penned = all("cow").stream().filter(p -> p.x() > 28 && p.x() < 35 && p.z() > 18 && p.z() < 25).count();
		report("free cows: %.0f blocks apart, %.0f two to four minutes later; %d still in the pen", before, after, penned);
		if (after > before * 0.75) throw new AssertionError("cows did not group");
		if (penned != 2) throw new AssertionError("pen holds " + penned);
	}

	/** Mean distance from the middle of the free cows. */
	private double spread() {
		List<Point> cows = all("cow").stream().filter(p -> !(p.x() > 28 && p.x() < 35 && p.z() > 18 && p.z() < 25)).toList();
		Point middle = new Point(cows.stream().mapToDouble(Point::x).average().orElseThrow(), cows.stream().mapToDouble(Point::z).average().orElseThrow());
		return cows.stream().mapToDouble(middle::distance).average().orElseThrow();
	}

	/**
	 * After a jump the game needs a moment of real time to wake the land around the player. Without waiting for it,
	 * fastSeconds would run the clock while the animals stand frozen.
	 */
	private void jump(Point to, String species) {
		teleport(to);
		long start = time();
		do {
			context.waitTicks(5);
			if (time() - start > 20 * 30) throw new AssertionError("the land around the player did not wake up");
		} while (all(species).isEmpty() || !compute(Herd::isLoaded)
				|| !server.computeOnServer(s -> s.overworld().isPositionEntityTicking(s.overworld().players().getFirst().blockPosition())));
	}

	private void hold(String species) {
		run(level -> {
			ItemStack stack = species == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(Ecology.id(species + "_bait")));
			level.players().getFirst().setItemInHand(InteractionHand.MAIN_HAND, stack);
		});
	}

	private List<Point> all(String species) {
		return server.computeOnServer(s -> animals(s.overworld()).stream().filter(e -> BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals(species))
				.map(e -> new Point(e.getX(), e.getZ())).toList());
	}

	private static List<Entity> animals(ServerLevel level) {
		return StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Animal && e.isAlive()).toList();
	}

	private double distance(List<Point> animals) {
		Point player = server.computeOnServer(s -> new Point(s.overworld().players().getFirst().getX(), s.overworld().players().getFirst().getZ()));
		return animals.stream().mapToDouble(player::distance).average().orElseThrow();
	}

	private void clear() {
		run(level -> animals(level).forEach(Entity::discard));
		seconds(2);
		if (server.computeOnServer(s -> !Herds.of(s.overworld()).all().isEmpty())) throw new AssertionError("an empty herd stayed");
	}
}
