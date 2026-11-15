/**
 * The economy hook (0.1.96): one currency for the pack, kept by an economy mod that implements
 * {@link net.camacraft.camafy.economy.EconomyProvider} and registers it with
 * {@link net.camacraft.camafy.economy.Economy#register}. Every other mod reads and changes balances through
 * {@link net.camacraft.camafy.economy.Economy}, asynchronously, with a reason for each change. While no economy mod is
 * registered, {@link net.camacraft.camafy.economy.StandInEconomy} keeps balances in small files that several servers
 * on one machine can share. Server logic on common classes only: no client classes, no network channel. The one
 * exception is {@link net.camacraft.camafy.economy.travel.TravelQuotes} (0.1.107), which tells a client the prices of a
 * travel menu it has open, so the menu can show them.
 *
 * <p>Switch: {@code [economy] enabled} in camafy-common.toml, or {@code -Dcamafy.economy=false}.
 */
package net.camacraft.camafy.economy;
