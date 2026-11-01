package net.camacraft.camafy.season;

/**
 * The four seasons, with the twelve sub-seasons and the six tropical seasons a year divides into. Named and ordered as
 * Serene Seasons' are ({@code sereneseasons.api.season.Season}), so the two map one to one.
 *
 * @since 0.1.59
 */
public enum Season {
    SPRING, SUMMER, AUTUMN, WINTER;

    /** A third of a season; a year starts with {@link #EARLY_SPRING}. */
    public enum SubSeason {
        EARLY_SPRING, MID_SPRING, LATE_SPRING,
        EARLY_SUMMER, MID_SUMMER, LATE_SUMMER,
        EARLY_AUTUMN, MID_AUTUMN, LATE_AUTUMN,
        EARLY_WINTER, MID_WINTER, LATE_WINTER;

        private static final SubSeason[] VALUES = values();

        public Season season() {
            return Season.values()[ordinal() / 3];
        }

        /**
         * The tropical season during this sub-season: Serene Seasons' mapping (its {@code SeasonTime.getTropicalSeason}),
         * the wet season peaking at the turn of winter into spring and the dry one at the turn of summer into autumn.
         */
        public Tropical tropical() {
            return Tropical.VALUES[((ordinal() + 11) / 2 + 5) % 6];
        }

        public static SubSeason byIndex(int index) {
            return VALUES[Math.floorMod(index, 12)];
        }

        /** The name commands take ({@code early_winter}). */
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** The season of biomes that have a dry and a wet season instead of four (Serene Seasons' tropical biomes). */
    public enum Tropical {
        EARLY_DRY, MID_DRY, LATE_DRY, EARLY_WET, MID_WET, LATE_WET;

        static final Tropical[] VALUES = values();

        public boolean wet() {
            return ordinal() >= EARLY_WET.ordinal();
        }
    }
}
