/**
 * The hold-to-charge mechanic Better Toss's throws and Nice Catch's casts share, the half that
 * runs on both sides: {@link net.camacraft.camafy.charge.HoldStrain HoldStrain} (how unsteady a
 * hold has become: steady at first, shakier the longer it is held) and
 * {@link net.camacraft.camafy.charge.AimScatter AimScatter} (the random aim error of a release).
 * Its client half, the hand tremble and the charge bar, is {@code client.charge}. Nothing here may
 * reference client classes; the build's {@code checkIsolation} enforces it.
 */
package net.camacraft.camafy.charge;
