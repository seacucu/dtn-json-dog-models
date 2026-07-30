# JSON dog models for Doggy Talents Next

Lets Doggy Talents Next load dog models that a **resource pack** supplies as data,
from `assets/<namespace>/doggytalents/dog_models/<name>.json`, and register them
under `<namespace>:<name>` so `skin.json` entries can select them with `use_model`.

Built and tested against **Minecraft 1.21.8 / Fabric**, DTN `1.18.63`
(upstream branch `1.21.7fabric-master`).

## Why this exists

The [Better Dogs X Doggy Talents Next][bdxdtn] resource pack cannot work on its
own. Its `skin.json` and textures load fine, but all 120 skins reference
`use_model: "betterdogs_dtn:<breed>"`, and the geometry for those breeds lives in
`doggytalents/dog_models/*.json` inside the pack — a path nothing in DTN reads.
DTN's own model API wants a `ModelLayerLocation`, i.e. geometry registered in
code, which a resource pack cannot provide.

So every Better Dogs skin silently falls back to the default dog model and then
samples a 3002x32 atlas through a 64x32 wolf UV layout. The result is scrambled
geometry, which is what people are reporting on the pack's comments page.

The pack's companion **mod** on Modrinth does supply the geometry in compiled
classes, via the `doggytalents.dog_model_configuration` entrypoint, but only for
1.20/1.20.1 Fabric and 1.21 NeoForge. This loader is an alternative that reads
the geometry the pack already ships, so no per-version mod is needed.

[bdxdtn]: https://www.curseforge.com/minecraft/texture-packs/better-dogs-x-doggy-talents-next-rp

## What is in here

| File | |
|---|---|
| `DogModelJsonLoader.java` | The loader. Original work. |
| `dtn-1.21.8.patch` | Four small edits to DTN: two to wire the loader in, two version bumps for 1.21.8. |

**No Doggy Talents Next source is included here** — see Licensing below.

## Applying it

You need JDK 21. Newer JDKs will not run the Gradle version this project uses.

On Windows, clone into a short path or turn on long path support first
(`git config --global core.longpaths true`). DTN's generated resources are nested
deeply enough that the checkout otherwise fails on `MAX_PATH` with
`Filename too long`.

```sh
git clone --depth 1 --branch 1.21.7fabric-master \
  https://github.com/DashieDev/DoggyTalentsNext.git dtn-fabric
cd dtn-fabric

git apply ../dtn-1.21.8.patch
cp ../DogModelJsonLoader.java src/main/java/doggytalents/client/entity/model/

JAVA_HOME=/path/to/jdk-21 ./gradlew remapJar
```

The jar lands in `build/libs/`. Put it in your `mods` folder together with
Fabric API and Forge Config API Port.

## Using it with Better Dogs X Doggy Talents Next

The pack and this loader are two halves of the same thing — neither does anything
on its own.

- Resource pack: [CurseForge][bdxdtn] (the 1.21.1+ build, works as-is on 1.21.8)
  or [Modrinth][bdxdtn-mr]
- There is also a [companion mod][bdxdtn-mod] on Modrinth that supplies the same
  geometry in compiled classes. You do **not** need it if you are using this
  loader, and it only has 1.20/1.20.1 Fabric and 1.21 NeoForge builds anyway.

Steps:

1. Drop the pack's `.zip` into `resourcepacks/`.
2. Enable it in *Options -> Resource Packs*. Its `pack.mcmeta` declares
   `supported_formats: [0, 2147483647]`, so no version warning and no editing
   needed.
3. In game, open a dog's info screen and go to the **Style** tab, then **skin**.
4. Search by name — typing `retriever` finds the three Golden Retriever variants —
   then **Apply**.

If the pack is enabled but the breeds render as scrambled geometry, the loader is
not active: check the log for a line from `doggytalents/dogModelJson` reporting
how many models were registered.

Skins are stored on the dog as a hash of the texture, so disabling the pack later
leaves existing dogs showing a missing texture rather than corrupting anything.
Pick a built-in skin again to recover.

For DTN's own features see the [DTN wiki][wiki].

[bdxdtn-mr]: https://modrinth.com/resourcepack/better-dogs-x-doggy-talents-next!
[bdxdtn-mod]: https://modrinth.com/mod/better_dogs_x_doggy_talents_next
[wiki]: https://doggytalentsnext.wiki.gg/wiki/FAQ

## How it works

`DogTextureManager.prepare()` calls the loader **before** parsing `skin.json`.
That order matters: skin entries resolve their `use_model` against the model
registry while they are being parsed, so pack-supplied models have to be
registered by then.

Each model json is converted into a vanilla `LayerDefinition`. Its conventions
differ from vanilla's builders in three ways, all handled by the loader:

- Pivots and cube `from`/`to` are **absolute**, where vanilla wants them relative
  to the parent part and to the part's own pivot.
- Rotations are in **degrees**, not radians.
- The vertical axis points **up from the ground**, where vanilla model space
  points down from the top. This needs the same `24 - y` flip Blockbench applies
  when exporting an entity model, which in turn means a cube's origin is the
  json's `to.y` rather than `from.y` (vanilla grows boxes downward), and that
  `x` and `z` rotations are negated while `y` is not.

Models are resolved as soon as they are registered rather than waiting for
`DogModelRegistry.resolve()`, since they bake from their own layer definition and
never need the render context. Packs cannot shadow a model that is already
registered, so the built-in models are safe.

`render_talent_model` and `scale_baby` are ignored — `DogModelProps` has no
counterpart for them.

## Licensing

Read this before forking.

**Doggy Talents Next is dual-licensed.** `LICENSE.txt` is LGPLv3, but the
project's README limits that to the parts still inherited from the older Doggy
Talents. A large set of DTN-exclusive features is All Rights Reserved,
copyright MashXP and DashieDev — and that list explicitly includes the skin
system, which is what the patch here touches.

That is why this repository ships a patch instead of a fork. Redistributing
DTN's source, modified or not, is not something its license clearly permits. Get
the source from [upstream][upstream] yourself. The patch reproduces six lines of
it as diff context and nothing more.

`DogModelJsonLoader.java` is original work, released under **LGPL-3.0-or-later**
for compatibility with the part of DTN it plugs into.

No assets from Better Dogs or Better Dogs X Doggy Talents Next are included. The
latter's mod distribution is All Rights Reserved; none of its code was used here,
and the loader was written independently against the pack's data format.

Not affiliated with the authors of Doggy Talents Next, Better Dogs, or
Better Dogs X Doggy Talents Next.

[upstream]: https://github.com/DashieDev/DoggyTalentsNext
