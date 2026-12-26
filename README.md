# Ecology

> ## This is not our original idea
>
> This mod is highly inspired by **Klei_Wright** and the video
> **[How can we make Minecraft feel alive? (It isn't structures)](https://www.youtube.com/watch?v=cBmt2FNP1Ug)**.
> Watch it first: it explains the idea better than this page does.
>
> Klei_Wright also made the art for it and shares it for others to build with:
> **[Tundra Game Drop Assets](https://www.planetminecraft.com/texture-pack/tundra-game-drop-assets/)**
> (CC-BY-NC-SA-4.0, with credit there to Parrie43's Prettier Cows).
>
> From the video: a living tundra, muskox that keep together in herds, lichen that grows and is grazed, polar bears that hunt
> the herds, and animals that recover or die out by themselves. Part of that is built here so far, see below.
>
> This is an unofficial fan project. Klei_Wright has not made, checked or approved it.

## Made with AI

This mod is created with AI: Claude, by Anthropic.

- **Human (MaxDBerg), systems architect:** designs how the systems should work and behave, such as herds that travel while
  nobody is near and the bait bags. Chose Klei_Wright's idea to build on.
- **AI, implementation:** builds those systems. All code and tests, the muskox model, all textures and icons (drawn by scripts
  the AI wrote), and the texts, this page included.

Whether that is a problem is up to you. You should know it before you use the mod.

## The mod

Fabric mod for Minecraft 26.4.1. Goal: every biome has its own ecology, and it goes on when nobody is looking.
First part: herds that live in the world, travel, breed and can be domesticated, and baits.

## What works

- **Herds.** A herd is one record (animals, route, how far along). Far from players only that record moves. Near a player
  its animals appear where the record says, walk on, and the record follows them.
- **Same behaviour for every species**: muskox, cow, sheep, pig, chicken, horse. The rules are in
  `src/main/resources/data/ecology/ecology/species/<name>.json` (home, biomes to avoid, speed, rests, herd size on the move,
  share lost on the way, bait, how many live together, how much space they need). A new species needs a file there, no code.
- **Baits.** Hold the right bait and animals within 24 blocks follow you. One muskox that notices brings its herd. The herd
  forgets its journey and stays around where you leave it. Bait is not used up.
- **Dead is dead.** Herds are made together with new land, one for most squares of 96 blocks.
  Minecraft adds no animals of these six species, and no wolves, later. In a world that already exists, the animals that are there form herds.
- **Grazing.** A resting herd does not stand still: by day it grazes its way around a place about 80 blocks across.
- **Fleeing.** When one animal is hurt, or a wolf that is after them comes within 4 blocks, the whole herd runs the same way
  and grazes elsewhere afterwards; a herd on a journey goes on with it. Not all look up at the same moment, so a wolf
  sometimes gets one. Muskox do not run: four adults or more stand in a ring, calves inside, and butt whoever comes close.
- **Wolves live in packs** that are records like herds: they hunt, starve and have pups while nobody is near. One kill feeds
  the whole pack, and then it leaves herds alone for about three days of the game. Hungry packs search around their home,
  further each day, do not notice every herd, and move to other land when they find nothing. Without food one dies every two
  days. They take sheep, pigs and chickens alone, cows with two, horses and muskox with three; fewer only try when they
  starve, and their bites do less. They prefer the young, the wounded and those away from the others, and go around a ring of
  muskox until one loses its nerve. A herd that sees them in time gets away: in tests a pack of five had to try two to four
  times for one meal. Penned animals are safe, domesticated ones without a fence are not. Packs keep apart, about one for
  every 30 to 50 herds. The rules are in `src/main/resources/data/ecology/ecology/predator/wolf.json`.
- **Carcasses.** What a pack kills drops nothing and stays on the ground: fresh for one day of the game, spoiled for one and a
  half, then ten days as a skeleton. With a sword or an axe you can cut one piece of meat off a fresh one, and a hide off a
  large one, but the pack that eats there comes after you. Spoiled ones give rotten flesh, skeletons bones. Foxes eat from
  them once the hunters have gone, and then they are gone sooner. Kills that nobody saw leave them too.
- **Dangerous places.** Herds leave land where two or more lie close together, do not settle there, and walk around it.
- **Memory.** People are no threat until they prove to be one. A herd keeps its distance for two days of the game from a player
  who hurt one of them, and runs from one who killed one of them for twenty days, longer after each death. Bait does not
  help then. Other players can still come close. Nobody remembers a death that nobody saw.
- **Stress.** Animals that see one of their own killed have no calves and give no milk, wool or eggs for three days of the
  game, up to ten after several deaths, and calm down faster in good living conditions. A wolf upsets a wild herd for one day.
  They see over fences and through glass and leaves, up to 16 blocks, not through solid blocks or doors. So lead an animal
  out of sight before you slaughter it.
- **Neighbours move in.** A herd grows slowly, splits when it is full and a quarter of the land around is free, and
  half of it looks for a new place. So there is always somewhere to go: at any time about one herd in six is on a journey. A herd with fewer
  than four animals looks for others to join. Where a large area stays empty for ten days of the game, a herd walks in from
  land nobody has seen.
- **Living conditions.** Animals breed, wild or fed, only with enough space, open sky above part of it, company, and for
  muskox snowy land. Otherwise they refuse the food and you are told why. Sneak and use an empty hand on an animal to ask.
- **Fences.** Wild animals in a pen are a herd like any other and leave when there is a way out. While nobody is near, a pen
  stands still.
- **Domesticated animals** wear a yellow ear tag. A calf bred by a player is one from birth, its parents the second time they
  are bred; so are chicks from thrown eggs and the animals of villages. They keep together, never join a wild herd, stay
  around their home without a fence, and breed only when fed. Lead them elsewhere and that becomes home.
- An animal you name, leash, ride, tame or feed leaves its herd. So does one that is left behind on the way.

Bait is a bag of processed feed. Feed Bag: 3 leather and 1 string. Then the bag plus food in any order gives one bait:

| Bait | Bag filled with |
|---|---|
| Muskox | 4 of glow lichen, moss carpet, short grass, fern |
| Cow | 4 wheat |
| Sheep | 2 wheat, 2 short grass |
| Pig | 4 of carrot, potato, beetroot |
| Chicken | 4 of any chicken seeds |
| Horse | 2 wheat, apple, carrot |

Glow lichen stands in until the mod has its own tundra lichen (`tags/item/muskox_food.json`).

## Try it

    /ecology spawn ecology:muskox 12
    /ecology send <x> <z>
    /ecology spawn ecology:wolf 5
    /ecology hunger          the nearest pack goes hunting
    /ecology list
    /ecology show

The last one draws every herd within 400 blocks, also through hills, until you use it again: a box around the herd and each
of its animals, what it is doing and for how long, a line to where it wants to go, and a circle around the land it grazes
on. Green is grazing, blue travelling, red alarmed, yellow following bait, orange walking away from someone, purple shut in,
grey resting, pink a pack of wolves. A pole is a herd that is only a record now, because nobody is near.

## Not there yet

- No food, lichen or bears yet. Land from before 0.7.0 gets no packs of its own: wolves that are there form packs, and others
  may move in. Bad conditions stop breeding, but nobody weakens or dies of them yet. The rules for those have been tried out
  in a separate simulation, not in the game yet.
- Muskox model, textures, bait icons and sounds are placeholders.
- In rough forest an animal can get stuck. After 45 seconds it is set down back in the herd if no player is within 24 blocks
  (after 3 minutes even if one is). Now and then it is left behind instead.
- Chicks show no ear tag, because their model has no head to hang it on.
- Numbers are first guesses. In new land there is a herd for every 80 to 100 chunks, water included, and the nearest one is
  usually within 90 blocks; that is still fewer animals than in plain Minecraft.
- All herds are saved in one file. 3000 herds took about 1 ms each second and 140 kB, measured with herds nobody had met; one
  that has been met takes more.

## Build and test

Needs Java 25. The first line keeps Gradle's downloads in this folder; leave it out to use the usual place:

    export GRADLE_USER_HOME="$PWD/.gradle-home"
    ./gradlew build -x runClientGameTest     # build/libs/ecology-<version>.jar
    ./gradlew runClient                      # play
    tools/gametest.sh                        # all game tests
    tools/gametest.sh WildTest:taiga:7       # one test, other biome and seed
    tools/gametest.sh PenTest:fence LifeTest:days   # parts of a test, at the same time

The game tests run the real game on a hidden Windows desktop (`tools/hidden.py`), so nothing flashes on screen. They run game
time as fast as it goes and take pictures from the air, in `build/run/<test>/screenshots`
(`build/run` is a link to the temp folder on the SSD; on the hard disk, saving test worlds takes minutes). Do not run
`./gradlew runClientGameTest` directly: that opens a window. Each needs about 3 GB of memory; four at a time is fine
with 32 GB. If a game hangs in the main menu, run that one again.

The game tests need Windows, Git Bash and Python.

## License

MIT, see `LICENSE`. That covers the files in this repository: code, model, textures and icons are made for this mod.
Nothing from Klei_Wright's Tundra Game Drop Assets is included. That pack has its own license, CC-BY-NC-SA-4.0: credit the
author, no commercial use, share changes under the same license.

Not an official Minecraft product; not approved by or associated with Mojang or Microsoft.
