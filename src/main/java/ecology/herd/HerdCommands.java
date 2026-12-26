package ecology.herd;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import ecology.core.Point;
import ecology.species.Species;
import java.util.Comparator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.coordinates.ColumnPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.world.entity.AgeableMob;

/** /ecology spawn, send, list and show, for trying things out. */
public final class HerdCommands {
	private static final SimpleCommandExceptionType NO_SPECIES = new SimpleCommandExceptionType(Component.literal("No such species"));
	private static final SimpleCommandExceptionType NO_HERD = new SimpleCommandExceptionType(Component.literal("There are no herds here"));

	private HerdCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("ecology")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
				.then(Commands.literal("spawn").then(Commands.argument("species", IdentifierArgument.id())
						.then(Commands.argument("animals", IntegerArgument.integer(1, 64)).executes(c -> spawn(c.getSource(),
								IdentifierArgument.getId(c, "species"), IntegerArgument.getInteger(c, "animals"))))))
				.then(Commands.literal("send").then(Commands.argument("to", ColumnPosArgument.columnPos())
						.executes(c -> send(c.getSource(), ColumnPosArgument.getColumnPos(c, "to")))))
				.then(Commands.literal("show").executes(c -> show(c.getSource())))
				.then(Commands.literal("list").executes(c -> list(c.getSource()))));
	}

	/** A herd where the player stands, about one calf to every five adults. */
	private static int spawn(CommandSourceStack source, Identifier id, int animals) throws CommandSyntaxException {
		Species species = Herds.species(source.getLevel(), id);
		if (species == null) throw NO_SPECIES.create();
		int calves = animals / 6;
		Herds.of(source.getLevel()).add(id, here(source), animals - calves, calves, AgeableMob.BABY_START_AGE);
		source.sendSuccess(() -> Component.literal("Herd of " + animals + " " + id), true);
		return animals;
	}

	private static int send(CommandSourceStack source, ColumnPos to) throws CommandSyntaxException {
		Herds herds = Herds.of(source.getLevel());
		Herd herd = herds.all().stream().min(Comparator.comparingDouble(h -> h.centre().distance(here(source)))).orElseThrow(NO_HERD::create);
		herds.send(source.getLevel(), herd, new Point(to.x() + 0.5, to.z() + 0.5));
		int blocks = (int) herd.route().length();
		source.sendSuccess(() -> Component.literal("Nearest herd leaves, " + blocks + " blocks to go"), true);
		return blocks;
	}

	private static int show(CommandSourceStack source) throws CommandSyntaxException {
		boolean on = HerdView.toggle(source.getPlayerOrException());
		source.sendSuccess(() -> Component.literal(on ? "Herds are shown. The same command hides them" : "Herds are hidden"), false);
		return on ? 1 : 0;
	}

	private static int list(CommandSourceStack source) {
		var herds = Herds.of(source.getLevel()).all();
		for (Herd h : herds) {
			Point p = h.centre();
			String line = "%s: %d animals at %.0f, %.0f, %s, %s".formatted(h.speciesId(), h.size(), p.x(), p.z(),
					h.isLoaded() ? "loaded" : "unloaded",
					h.travelling() ? "%.0f of %.0f blocks".formatted(h.progress(), h.route().length())
							: (h.alarmed() ? "alarmed" : h.penned() ? "shut in" : h.grazing() ? "grazing" : "resting") + (h.thrives() ? "" : ", missing something") + (h.upset() ? ", stressed" : "")
									+ (h.remembered() > 0 ? ", remembers " + h.remembered() : ""));
			source.sendSuccess(() -> Component.literal(line), false);
		}
		if (herds.isEmpty()) source.sendSuccess(() -> Component.literal("No herds"), false);
		return herds.size();
	}

	private static Point here(CommandSourceStack source) {
		return new Point(source.getPosition().x, source.getPosition().z);
	}
}
