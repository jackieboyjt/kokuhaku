# The country round Chinetsu: hamlets and paths

Design notes for the hamlets in the generated countryside (`world/terrain/Country.java`, `Hamlets.java`).

## What the reference builds do

Most Japanese village and countryside builds on Planet Minecraft, CurseForge and the schematic sites have the same
handful of things in common. They are what make a group of houses read as a Japanese hamlet rather than a Minecraft
village with a pagoda roof:

- **Satoyama layout.** Houses sit along the foot of a wooded hill, with the paddies spread out in front of them
  and the woods behind. The houses aren't on the fields: they're on the dry edge between field and forest, on
  terraced yards held up by dry-stone walls (*ishigaki*).
- **Minka farmhouses.** Big hipped roofs that come down low over a one-storey house: thatch on the old ones,
  thatch that's been capped in red or blue corrugated tin (*totan*) on most of the ones still lived in, kawara tiles
  on the newer ones. Dark posts, boards along the bottom of the walls and earth or white plaster above, paper
  screens, and an *engawa* veranda along the garden side under the eaves.
- **The yard round the house.** A white plaster storehouse (*kura*) with a tiled gable roof and small shuttered
  windows; an open-fronted shed with firewood stacked along the back and a white kei truck in it; a well; the washing
  out on a bamboo pole; a vegetable plot; a persimmon tree with the fruit left on into winter; potted plants by the
  door.
- **Things by the road.** Small stone Jizo statues in red bibs, a little roadside shrine (*hokora*), a bus-stop
  shelter with a bench and a vending machine glowing next to it, stone lanterns, bamboo racks with rice hung to dry
  (*hazakake*) at the edge of the fields.
- **Fishing hamlets** are tighter: two-storey houses of charred black boards packed along narrow lanes, a pent roof
  over the ground floor, a co-op shed on the quay with white polystyrene fish boxes stacked inside, a stone jetty
  with boats tied up and tetrapods heaped round its end, a small red-and-white harbour light, boats drawn up on the
  sand, racks of squid and nets drying, and very often a little red torii on a rock out in the water.
- **Mountain temples** are reached up a long, straight flight of stone steps with lanterns up the sides, through a
  roofed gate in a white wall with a tiled cap. Inside: raked gravel, paving stones straight up the middle to the
  main hall on its stone platform, a bell tower with a big bronze bell, a covered water basin, stone lanterns in
  pairs, old cedars. The graves are on terraces to one side: grey stones on plinths, wooden tablets (*sotoba*)
  stood up behind them, flowers in front.
- **Paths** that look as if they've been walked for a long time: graded into the hillside, stone steps where it's
  steep, a plank bridge with a rail over each river, a signpost where two paths meet.

## What was built

| Hamlet | Where | What's in it |
|---|---|---|
| Tanohara (田ノ原), farming | about -950 0, the foot of the hill west of town, the paddies south of it | thatched minka, a red-tin minka, a tiled house, a kura, a shed with a kei truck, a well, vegetable plots, washing lines, persimmon, pine and cherry trees, rice-drying racks, a bus stop with a vending machine, Jizo and a hokora, stone lanterns |
| Hamaura (浜浦), fishing | about -395 150, on the cove south-east of town | seven close-set houses (three of them two storeys, black boards or white plaster, tile or tin roofs) on two sides of a cross lane, a tobacco shop with its machines, a net store and a boat shed, the co-op shed with fish boxes and the kei truck, a stone jetty with three boats tied up, tetrapods and a harbour light, boats drawn up on the sand, squid-and-net racks, a well, a torii on the rock in the cove |
| Koun-ji (光雲寺), temple | about -281 -130, on the hill east of town above the paddies | a long flight of steps with lanterns, a roofed gate with lanterns and the temple's name board, a plastered wall with a tiled cap round a gravel precinct, the main hall on a stone platform, a bell tower with a bronze bell, a water basin, stone lanterns, cedars, pine and maple, a terrace of graves with sotoba and flowers |
| Yamamiya (山宮), hill shrine | about -1004 -45, on the shoulder of the hill behind Tanohara | a long flight of steps up from the end of Tanohara's lane, a red torii, a small hall under a tiled roof, a pair of stone lanterns, cedars and a maple |

## The paths

The town's four paths out each lead somewhere now, and a few country paths join things up:

| Path | From | To |
|---|---|---|
| West | the end of the path out of town | down off the hill to Tanohara's lane |
| Yamamiya | the west end of Tanohara's lane | up the steps to the hill shrine |
| East | the end of the path out of town | up the hill to Koun-ji's back gate |
| East lane | the ski ground's lodge | down the east side of town, across the east path, to Hamaura |
| Temple path | the east lane | across the paddies and over the corner of the pond on a plank bridge, to the foot of Koun-ji's steps |
| Shore path | Hamaura | west along the shore to where the south path out of town comes down to the sea |
| Station | Hamaura | to the town's edge by the halt at the railway's south-east corner |
| North (with the mountains) | the end of the north path out of town | round the foot of the mountains to the ski ground |

The paths are graded into the land, with stone-brick steps where they're steep, a plank bridge with a rail over each
river, stone lanterns (and here and there a Jizo) along the way, and a signpost at each end with the names in kana and
how they read.

## Rules kept to

- Never stone, cobblestone, mossy cobblestone, andesite, polished andesite or mossy stone bricks: the map's texture
  pack turns them into dark cladding panels. Walls and steps are tuff, deepslate (cobbled, polished, bricks, tiles),
  calcite, stone bricks, mud bricks and packed mud.
- Prefer blocks the pack doesn't touch (deepslate, mud, bamboo, mangrove, crimson and warped wood, copper), because
  the pack redraws most of the older blocks as furniture: barrels and droppers are vending machines, birch fence gates
  are bicycles, hay is tatami, stripped spruce is a bookshelf. Those are used on purpose (tatami floors, bicycles).
  Thatch is muddy mangrove roots, edged in mangrove roots; red tin is crimson, blue tin is warped wood.
- Everything is placed from a plan a chunk at a time and only inside that chunk, so the result is the same whichever
  order the chunks are made in. Trees, bamboo, boulders and torii stay out of the hamlets so nothing grows into them.
