package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.WeatherCell;

import java.util.List;

/** The cells one level knows: the server's live cells, or a client's synced ones. */
public interface WeatherSource {
    WeatherCell[] NONE = new WeatherCell[0];

    boolean isEmpty();

    /**
     * Cells whose area may contain the column {@code (x, z)}, in ascending priority (then id).
     * Never null; never modify it. Safe to call from any thread.
     */
    WeatherCell[] candidates(double x, double z);

    /** Every cell, in no particular order. Owner thread only. */
    List<? extends WeatherCell> cells();

    /** Whether cells stand still ({@code doWeatherCycle} off). */
    boolean frozen();
}
