package net.camacraft.camafy.weight;

import java.util.List;

/**
 * The built-in weight tables, shipped as the defaults of the config lists so every value can be
 * tuned. They are WeightRS's tables, plus the non-living entities whose hitbox is far bigger than
 * the thing itself (a 0.5 m arrow hitbox at the default density weighed almost 19 kg, an
 * experience orb the same, and a lingering potion cloud 2.7 tonnes). All weights are in kg.
 * Ids that aren't registered are simply never matched, so the tables also carry the mobs and boats
 * Vanilla Backport adds (happy ghast, creaking, armadillo, pale oak boats): without an entry the
 * 4-block happy ghast weighed about 9.6 tonnes.
 */
final class DefaultWeights {
    private DefaultWeights() {}

    /** Absolute weights at the entity's normal size. Anything unlisted is hitbox volume × density. */
    static final List<String> ENTITY_WEIGHTS = List.of(
            "minecraft:player=75",
            // passive / small
            "minecraft:allay=0.5",
            "minecraft:armadillo=5",
            "minecraft:armor_stand=15",
            "minecraft:axolotl=5",
            "minecraft:bat=0.3",
            "minecraft:bee=0.5",
            "minecraft:cat=4",
            "minecraft:chicken=3",
            "minecraft:cod=2",
            "minecraft:endermite=1",
            "minecraft:fox=8",
            "minecraft:frog=1.5",
            "minecraft:ocelot=10",
            "minecraft:parrot=1",
            "minecraft:pufferfish=1",
            "minecraft:rabbit=2",
            "minecraft:salmon=3",
            "minecraft:silverfish=1",
            "minecraft:squid=10",
            "minecraft:glow_squid=10",
            "minecraft:tadpole=0.1",
            "minecraft:tropical_fish=0.5",
            "minecraft:vex=0.5",
            // medium
            "minecraft:cave_spider=15",
            "minecraft:creeper=60",
            "minecraft:drowned=75",
            "minecraft:evoker=65",
            "minecraft:goat=80",
            "minecraft:husk=75",
            "minecraft:illusioner=65",
            "minecraft:phantom=15",
            "minecraft:piglin=80",
            "minecraft:pillager=75",
            "minecraft:sheep=90",
            "minecraft:skeleton=45",
            "minecraft:snow_golem=100",
            "minecraft:spider=40",
            "minecraft:stray=45",
            "minecraft:strider=100",
            "minecraft:turtle=120",
            "minecraft:villager=70",
            "minecraft:vindicator=80",
            "minecraft:wandering_trader=70",
            "minecraft:witch=65",
            "minecraft:wither_skeleton=70",
            "minecraft:wolf=35",
            "minecraft:zombie=75",
            "minecraft:zombie_villager=75",
            "minecraft:zombified_piglin=80",
            "minecraft:piglin_brute=120",
            "minecraft:enderman=120",
            "minecraft:panda=120",
            // heavy
            "minecraft:blaze=25",
            "minecraft:ghast=30",
            "minecraft:happy_ghast=30",
            "minecraft:creaking=150",
            "minecraft:camel=450",
            "minecraft:cow=650",
            "minecraft:dolphin=150",
            "minecraft:donkey=300",
            "minecraft:elder_guardian=1000",
            "minecraft:ender_dragon=5000",
            "minecraft:giant=1200",
            "minecraft:guardian=300",
            "minecraft:hoglin=500",
            "minecraft:horse=450",
            "minecraft:iron_golem=3000",
            "minecraft:llama=150",
            "minecraft:trader_llama=150",
            "minecraft:mooshroom=650",
            "minecraft:mule=350",
            "minecraft:pig=150",
            "minecraft:polar_bear=450",
            "minecraft:ravager=1800",
            "minecraft:shulker=250",
            "minecraft:skeleton_horse=250",
            "minecraft:zombie_horse=250",
            "minecraft:sniffer=850",
            "minecraft:warden=2500",
            "minecraft:wither=1000",
            "minecraft:zoglin=500",
            // vehicles & misc (non-living)
            "minecraft:boat=60",
            "minecraft:chest_boat=110",
            "minecraft:pale_oak_boat=60",
            "minecraft:pale_oak_chest_boat=110",
            "minecraft:minecart=180",
            "minecraft:chest_minecart=280",
            "minecraft:hopper_minecart=350",
            "minecraft:furnace_minecart=400",
            "minecraft:tnt_minecart=250",
            // other mods' vehicles: weighed by hitbox an Automobility car came to 99 kg, light enough for a player to drag
            // on a lead (cars are meant to be heavy: they tow, they aren't towed); RIAutomobility's bigger cars (lorry, DMC-12)
            // and its multi-part hitbox entity, which mustn't add a second weight to what the car already weighs
            "automobility:automobile=1000",
            "riautomobility:riautomobile=1500",
            "riautomobility:hitbox=0",
            // small objects with big hitboxes
            "minecraft:arrow=0.05",
            "minecraft:spectral_arrow=0.05",
            "minecraft:trident=2",
            "minecraft:snowball=0.1",
            "minecraft:egg=0.06",
            "minecraft:ender_pearl=0.2",
            "minecraft:potion=0.5",
            "minecraft:experience_bottle=0.5",
            "minecraft:firework_rocket=0.5",
            "minecraft:fishing_bobber=0.05",
            "minecraft:item_frame=1",
            "minecraft:glow_item_frame=1",
            "minecraft:painting=5",
            // weightless: effects and invisible helpers
            "minecraft:experience_orb=0",
            "minecraft:area_effect_cloud=0",
            "minecraft:interaction=0"
    );

    /**
     * Density overrides (kg/m³) for entities that change size, where one absolute weight would be
     * wrong: slimes grow, so volume × density weighs every size correctly.
     */
    static final List<String> ENTITY_DENSITIES = List.of(
            "minecraft:slime=140",
            "minecraft:magma_cube=300"
    );

    /**
     * Item weight overrides (kg per single item). Block items are normally priced from the block
     * mass source (Valkyrien Skies) instead, so this list is mostly for non-block items.
     *
     * <p>They match the block-item price ({@code itemBlockMassMultiplier}, one litre of the block
     * by default): nine ingots weigh what the storage block they craft into weighs as an item, and
     * nine nuggets one ingot. With VS's masses (iron block 7850 kg, gold 19300, copper 9000,
     * netherite 89680, diamond 3500, emerald 2750, coal 1500) an iron ingot is 0.87 kg and an iron
     * block item 7.85 kg. Netherite scrap is what's left of an ingot after its four gold ingots.
     */
    static final List<String> ITEM_WEIGHTS = List.of(
            "minecraft:iron_ingot=0.87",
            "minecraft:copper_ingot=1",
            "minecraft:gold_ingot=2.14",
            "minecraft:netherite_ingot=9.96",
            "minecraft:netherite_scrap=0.35",
            "minecraft:diamond=0.39",
            "minecraft:emerald=0.31",
            "minecraft:coal=0.17",
            "minecraft:raw_iron=0.87",
            "minecraft:raw_copper=1",
            "minecraft:raw_gold=2.14",
            "minecraft:iron_nugget=0.097",
            "minecraft:gold_nugget=0.24",
            "minecraft:ender_pearl=0.2",
            "minecraft:feather=0.01",
            "minecraft:paper=0.01",
            "minecraft:stick=0.1"
    );

    /**
     * The {@link #ITEM_WEIGHTS} defaults before 0.1.4 (config version 1), when block items weighed
     * their whole placed block (an oak log 800 kg) and ingots matched real bars. Entries a config
     * still holds verbatim are moved to the new values; see {@code WeightConfig}.
     */
    static final List<String> ITEM_WEIGHTS_V1 = List.of(
            "minecraft:iron_ingot=4",
            "minecraft:copper_ingot=4",
            "minecraft:gold_ingot=8",
            "minecraft:netherite_ingot=20",
            "minecraft:netherite_scrap=5",
            "minecraft:diamond=0.5",
            "minecraft:emerald=0.5",
            "minecraft:coal=1",
            "minecraft:raw_iron=5",
            "minecraft:raw_copper=5",
            "minecraft:raw_gold=10",
            "minecraft:iron_nugget=0.45",
            "minecraft:gold_nugget=0.9",
            "minecraft:ender_pearl=0.2",
            "minecraft:feather=0.01",
            "minecraft:paper=0.01",
            "minecraft:stick=0.1"
    );
}
