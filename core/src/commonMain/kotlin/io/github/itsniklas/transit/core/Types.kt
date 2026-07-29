package io.github.itsniklas.transit.core

/** Silhouette class. Drives both the map icon and the disc-preview shadow. */
enum class Cat { JET, B757, WIDE, QUAD, RJ, BIZ, PROP, GA, HELI }

/**
 * Ordered rules over the ICAO type designator; first match wins. The ADS-B emitter
 * category is consulted only when no rule matched.
 */
private val TYPE_CAT_RULES: List<Pair<Regex, Cat>> = listOf(
    // C17$ is anchored on purpose: C172 is a Cessna, not a Globemaster.
    Regex("^(A38|B74|A34|AN1|IL7|C17$|A400|K35|C5M)") to Cat.QUAD,
    Regex("^B75") to Cat.B757,
    Regex("^(A30|A31[0]|A33|A35|B76|B77|B78|MD11|DC10|L101|IL96)") to Cat.WIDE,
    // RJ is a *shape*, not a size class: the rear-engined, T-tailed regional jets, which the
    // 727 outline fits. The E-Jets (E190/E195) deliberately do not belong here — they are
    // conventional wing-mounted twins, so the 737 outline is the closer likeness.
    Regex("^(CRJ|E13|E14|F70|F100|MD8|MD9|DC9|B71|B72|RJ|B46)") to Cat.RJ,
    // Turboprops, including the King Air and 1900 families — BE20/BE30/BE9L/B190/B350 are
    // turbine twins and must be taken before the broad piston-Beech rule below.
    Regex("^(AT[457]|DH8|SF3|SB20|D22|D32|F50|JS[34]|B19|B35[0-9]|BE(9|10|20|30|99)|E12|SW4|C130|C30J|AN[123]|L410|PC6|P180|C208|EMB1|PAY)") to Cat.PROP,
    Regex("^(C2[05]|C5[0-6]|C68|C7[05]|GLF|GL[567]|GLEX|CL[36]|LJ|FA[578]|F2TH|F900|H25|HDJT|PRM1|E5[05]|E54|PC24|G15|G28|ASTR|BE4|SF50)") to Cat.BIZ,
    // Light aircraft. `BE[0-9]` is deliberately broad and deliberately last of the Beeches:
    // the turbine and jet Beeches are consumed above, so whatever reaches here is a piston
    // single or twin. Without it a Bonanza (BE35) matched nothing at all and fell through to
    // the jet default — wrong icon, and a 38 m shadow on the disc instead of 8 m.
    Regex("^(C1[0-9]{2}|C2[0-9]{2}|P2[48]|P3[24]|P06|P46|PA[0-9]|DA[0-9]|DV20|DR40|SR2|S2[02]|M20|BE[0-9]|AA5|GA7|TBM|PC12|AQUI|RV[0-9]|RF[0-9]|G109|DIMO|LGEZ|VELO|GLID|DG[0-9]|AS[23][0-9]|SF2[0-9]|K21|DUOD|JANU|VENT)") to Cat.GA,
    Regex("^(EC[0-9]|AS[35]|H1[2-6]|H47|H60|UH1|R22|R44|R66|B06|B10|B4[01234]|A109|A139|AW|S76|S92|MI8)") to Cat.HELI,
)

fun typeCategory(icaoType: String?, emitterCat: String?): Cat {
    val t = (icaoType ?: "").uppercase()
    for ((re, c) in TYPE_CAT_RULES) if (re.containsMatchIn(t)) return c
    return when (emitterCat) {
        "A7" -> Cat.HELI
        // light / glider / ultralight
        "A1", "B1", "B4" -> Cat.GA
        "A2" -> Cat.PROP // small twin
        "A5" -> Cat.WIDE
        else -> Cat.JET
    }
}

/**
 * Map-icon size in dp, by class — bigger types get bigger icons.
 *
 * Sized for a phone held at arm's length outdoors, where the detail that distinguishes a
 * quad from a twin is a few pixels of engine pod. Rather than the desktop web version's
 * sizes, which were legible on a monitor and mush on a screen in sunlight.
 */
val CAT_SIZE: Map<Cat, Int> = mapOf(
    Cat.QUAD to 44, Cat.WIDE to 42, Cat.B757 to 38, Cat.JET to 36, Cat.RJ to 32,
    Cat.PROP to 30, Cat.BIZ to 28, Cat.GA to 26, Cat.HELI to 32,
)

/** [length, wingspan] in metres. Only the length is used, to scale the silhouette. */
val TYPE_DIMS: Map<String, Pair<Double, Double>> = mapOf(
    "A319" to (33.8 to 35.8), "A320" to (37.6 to 35.8), "A20N" to (37.6 to 35.8),
    "A321" to (44.5 to 35.8), "A21N" to (44.5 to 35.8),
    "B737" to (33.6 to 35.8), "B738" to (39.5 to 35.8), "B38M" to (39.5 to 35.9),
    "B739" to (42.1 to 35.8), "B39M" to (42.2 to 35.9),
    "BCS1" to (35.0 to 35.1), "BCS3" to (38.7 to 35.1), "E190" to (36.2 to 28.7),
    "E195" to (41.5 to 35.1), "E75L" to (31.7 to 28.7),
    "CRJ9" to (36.2 to 24.9), "AT76" to (27.2 to 27.1), "DH8D" to (32.8 to 28.4),
    "A332" to (58.8 to 60.3), "A333" to (63.7 to 60.3), "A339" to (63.7 to 64.0),
    "A343" to (63.7 to 60.3), "A359" to (66.8 to 64.8), "A35K" to (73.8 to 64.8),
    "A388" to (72.7 to 79.8),
    "B744" to (70.7 to 64.4), "B748" to (76.3 to 68.4), "B752" to (47.3 to 38.1),
    "B763" to (54.9 to 47.6), "B772" to (63.7 to 60.9), "B77W" to (73.9 to 64.8),
    "B788" to (56.7 to 60.1), "B789" to (62.8 to 60.1), "B78X" to (68.3 to 60.1),
    // Regionals and turboprops.
    "E75S" to (31.7 to 26.0), "E170" to (29.9 to 26.0), "E290" to (36.2 to 33.7),
    "E295" to (41.5 to 35.1), "CRJ2" to (26.8 to 21.2), "CRJ7" to (32.3 to 23.2),
    "AT43" to (22.7 to 24.6), "AT45" to (22.7 to 24.6), "AT72" to (27.2 to 27.1),
    "AT75" to (27.2 to 27.1), "DH8A" to (22.3 to 25.9), "DH8C" to (25.7 to 27.4),
    "SF34" to (19.7 to 21.4), "SB20" to (27.0 to 24.0), "F50" to (25.3 to 29.0),
    "JS41" to (19.3 to 15.9), "D228" to (16.6 to 17.0), "D328" to (21.3 to 21.0),
    "L410" to (14.4 to 19.9), "C208" to (11.5 to 15.9), "PC12" to (14.4 to 16.3),
    "TBM7" to (10.6 to 12.7), "TBM8" to (10.6 to 12.7), "TBM9" to (10.7 to 12.8),
    "P180" to (14.4 to 14.0), "B350" to (14.2 to 17.7), "BE20" to (13.3 to 16.6),
    // Small turboprop twins, which would otherwise inherit an ATR's 26 m.
    "PAY2" to (10.6 to 13.0), "PAY3" to (13.2 to 14.5), "PA31" to (10.6 to 12.4),
    "P46T" to (9.1 to 13.1), "SW4" to (18.1 to 17.4), "D228" to (16.6 to 17.0),
    // Business jets.
    "C25A" to (12.9 to 14.4), "C25B" to (14.4 to 15.2), "C25C" to (15.5 to 15.8),
    "C56X" to (15.8 to 17.2), "C68A" to (21.9 to 21.0), "C750" to (22.0 to 19.4),
    "GLF4" to (26.9 to 23.7), "GLF5" to (29.4 to 28.5), "GLF6" to (29.4 to 28.5),
    "GL5T" to (30.3 to 28.7), "GLEX" to (30.3 to 28.7), "CL35" to (20.9 to 21.0),
    "CL60" to (20.9 to 19.6), "LJ45" to (17.7 to 14.6), "LJ75" to (17.7 to 15.6),
    "F2TH" to (20.2 to 19.3), "FA7X" to (23.4 to 26.2), "FA8X" to (24.5 to 26.3),
    "E55P" to (14.4 to 16.2), "E50P" to (12.8 to 12.3), "PC24" to (16.9 to 17.0),
    "H25B" to (15.6 to 15.7), "BE40" to (14.8 to 13.3),
    // Light aircraft.
    "C152" to (7.3 to 10.2), "C172" to (8.3 to 11.0), "C177" to (8.3 to 10.9),
    "C182" to (8.8 to 11.0), "C206" to (8.6 to 11.0), "C210" to (8.6 to 11.2),
    "P28A" to (7.3 to 10.7), "P28R" to (7.5 to 10.7), "PA34" to (8.7 to 11.8),
    "PA46" to (8.7 to 13.1), "DA40" to (8.1 to 11.9), "DA42" to (8.6 to 13.4),
    "DV20" to (6.6 to 10.9), "SR20" to (7.9 to 11.7), "SR22" to (7.9 to 11.7),
    "M20P" to (7.5 to 11.0), "BE36" to (8.4 to 10.2), "BE58" to (9.1 to 11.5),
    "BE33" to (7.9 to 10.2), "BE35" to (8.4 to 10.2), "BE55" to (8.2 to 11.5),
    "BE60" to (8.8 to 11.9), "BE76" to (8.8 to 11.6), "BE95" to (8.1 to 11.4),
    "BE23" to (7.8 to 9.8), "BE24" to (7.8 to 9.8), "BE99" to (13.6 to 14.0),
    "BE9L" to (10.8 to 14.0), "B190" to (17.6 to 17.6), "BE30" to (13.3 to 16.6),
    "RV14" to (6.4 to 8.2), "RV7" to (6.2 to 7.6), "AT8T" to (10.9 to 15.2),
    "AS32" to (8.0 to 17.0), "DG40" to (8.1 to 17.4),
    // Helicopters — length is the fuselage, which is what the silhouette draws.
    "EC35" to (12.2 to 10.2), "EC45" to (13.6 to 11.0), "EC30" to (12.4 to 10.7),
    "EC20" to (11.5 to 10.0), "EC55" to (14.1 to 12.6), "H125" to (12.9 to 10.7),
    "H135" to (12.2 to 10.2), "H145" to (13.6 to 11.0), "AS50" to (12.9 to 10.7),
    "R22" to (8.8 to 7.7), "R44" to (11.7 to 10.1), "R66" to (11.7 to 10.1),
    "B06" to (12.9 to 10.2), "B407" to (12.7 to 10.7), "B429" to (13.1 to 11.0),
    "A109" to (13.0 to 11.0), "A139" to (16.7 to 13.8), "S76" to (16.0 to 13.4),
    "H60" to (19.8 to 16.4), "UH1" to (17.4 to 14.6),
    // Military and freight types that squawk ADS-B.
    "A400" to (45.1 to 42.4), "C130" to (29.8 to 40.4), "C30J" to (34.4 to 40.4),
    "C17" to (53.0 to 51.8), "K35R" to (41.5 to 39.9), "A332" to (58.8 to 60.3),
    "E3TF" to (46.6 to 44.4), "P8" to (39.5 to 37.6), "AN12" to (33.1 to 38.0),
    "B462" to (26.2 to 26.3), "B463" to (30.0 to 26.3),
)

/** Generic narrowbody, for a type with no category either. */
val DEFAULT_DIMS: Pair<Double, Double> = 40.0 to 36.0

/**
 * Typical dimensions for each silhouette class, for types not in [TYPE_DIMS].
 *
 * The disc preview scales the shadow by true angular length, so a single fallback is wrong
 * by whatever the spread of real aircraft is: a Daher TBM given a narrowbody's 40 m is drawn
 * four times too large, which is the difference between "that will be a visible aeroplane"
 * and "that will be a speck". Falling back per class costs one map lookup and is never off by
 * more than about 30%.
 */
private val CAT_DIMS: Map<Cat, Pair<Double, Double>> = mapOf(
    Cat.QUAD to (70.0 to 65.0),
    Cat.WIDE to (63.0 to 60.0),
    Cat.B757 to (47.3 to 38.1),
    Cat.JET to (38.0 to 35.0),
    Cat.RJ to (32.0 to 26.0),
    Cat.BIZ to (17.0 to 17.0),
    Cat.PROP to (26.0 to 27.0),
    Cat.GA to (9.0 to 11.0),
    Cat.HELI to (13.0 to 12.0),
)

fun dimsFor(icaoType: String?): Pair<Double, Double> = dimsFor(icaoType, null)

/**
 * @param emitterCat the ADS-B emitter category, used only to pick a class when the type
 *   designator is unknown or absent.
 */
fun dimsFor(icaoType: String?, emitterCat: String?): Pair<Double, Double> {
    val t = (icaoType ?: "").uppercase()
    TYPE_DIMS[t]?.let { return it }
    if (t.isEmpty() && emitterCat == null) return DEFAULT_DIMS
    return CAT_DIMS[typeCategory(t, emitterCat)] ?: DEFAULT_DIMS
}
