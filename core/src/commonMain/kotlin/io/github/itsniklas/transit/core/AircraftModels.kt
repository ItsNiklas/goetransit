package io.github.itsniklas.transit.core

/**
 * ICAO type designator → spelled-out model name.
 *
 * The designators are the four-character (sometimes shorter) codes of ICAO Doc 8643,
 * *Aircraft Type Designators*. They reach us through the ADS-B feed's `t` field, which
 * the aggregator fills in from an aircraft register keyed by hex address — so the code is
 * as good as that register: often absent, occasionally stale, sometimes a designator that
 * post-dates this table.
 *
 * Unknown codes are therefore the normal case, not an error: [aircraftModelName] returns
 * `null` and [aircraftModelOrType] shows the raw designator, which is still meaningful to
 * a photographer. Nothing here throws and nothing needs a network call.
 *
 * Where a type was rebranded the current marketing name wins (Airbus H135, not
 * Eurocopter EC135), with the legacy name in parentheses when dropping it would make the
 * aircraft unrecognisable.
 */

/**
 * One table row. Manufacturer and model are stored apart so [aircraftManufacturer] can
 * group by maker without a second hand-maintained map, and [fullName] is precomputed
 * because the lookup sits on the per-frame render path.
 */
private class AircraftModel(val manufacturer: String, val model: String) {
    val fullName: String = "$manufacturer $model"
}

/** Table section: every entry shares one manufacturer, which is the common case. */
private fun MutableMap<String, AircraftModel>.byMaker(
    maker: String,
    vararg models: Pair<String, String>,
) {
    for ((code, model) in models) put(code, AircraftModel(maker, model))
}

private val MODELS: Map<String, AircraftModel> = buildMap {
    // ── Airbus: airliners, then the helicopters that kept their EC/AS designators ──
    byMaker(
        "Airbus",
        "A30B" to "A300B4",
        "A306" to "A300-600",
        "A3ST" to "A300-600ST Beluga",
        "A310" to "A310",
        "A318" to "A318",
        "A319" to "A319",
        "A19N" to "A319neo",
        "A320" to "A320",
        "A20N" to "A320neo",
        "A321" to "A321",
        "A21N" to "A321neo",
        "A332" to "A330-200",
        "A333" to "A330-300",
        "A338" to "A330-800neo",
        "A339" to "A330-900neo",
        "A342" to "A340-200",
        "A343" to "A340-300",
        "A345" to "A340-500",
        "A346" to "A340-600",
        "A359" to "A350-900",
        "A35K" to "A350-1000",
        "A388" to "A380-800",
        "BCS1" to "A220-100",
        "BCS3" to "A220-300",
        "A400" to "A400M Atlas",
        "C295" to "C295",
        "EC20" to "H120 Colibri (EC120)",
        "EC25" to "H225 Super Puma (EC225)",
        "EC30" to "H130 (EC130)",
        "EC35" to "H135",
        "EC45" to "H145 (EC145)",
        "EC55" to "H155 (EC155)",
        "EC75" to "H175 (EC175)",
        "H160" to "H160",
        "AS50" to "H125 Écureuil (AS350)",
        "AS55" to "AS355 Écureuil 2",
        "AS65" to "AS365 Dauphin 2",
        "AS32" to "AS332 Super Puma",
    )

    // ── Boeing, including the military types that squawk ADS-B over Europe ──
    byMaker(
        "Boeing",
        "B703" to "707-300",
        "B712" to "717-200",
        "B721" to "727-100",
        "B722" to "727-200",
        "B732" to "737-200",
        "B733" to "737-300",
        "B734" to "737-400",
        "B735" to "737-500",
        "B736" to "737-600",
        "B737" to "737-700",
        "B738" to "737-800",
        "B739" to "737-900",
        "B37M" to "737 MAX 7",
        "B38M" to "737 MAX 8",
        "B39M" to "737 MAX 9",
        "B3XM" to "737 MAX 10",
        "B741" to "747-100",
        "B742" to "747-200",
        "B743" to "747-300",
        "B744" to "747-400",
        "B74S" to "747SP",
        "B748" to "747-8",
        "B752" to "757-200",
        "B753" to "757-300",
        "B762" to "767-200",
        "B763" to "767-300",
        "B764" to "767-400",
        "B772" to "777-200",
        "B773" to "777-300",
        "B77L" to "777-200LR / 777F",
        "B77W" to "777-300ER",
        "B778" to "777-8",
        "B779" to "777-9",
        "B788" to "787-8 Dreamliner",
        "B789" to "787-9 Dreamliner",
        "B78X" to "787-10 Dreamliner",
        "B17" to "B-17 Flying Fortress",
        "B52" to "B-52 Stratofortress",
        "C17" to "C-17 Globemaster III",
        "K35R" to "KC-135R Stratotanker",
        "E3TF" to "E-3 Sentry",
        "P8" to "P-8 Poseidon",
        "H47" to "CH-47 Chinook",
        "F15" to "F-15 Eagle",
        "F18" to "F/A-18 Hornet",
    )

    byMaker(
        "McDonnell Douglas",
        "DC10" to "DC-10",
        "MD11" to "MD-11",
        "MD81" to "MD-81",
        "MD82" to "MD-82",
        "MD83" to "MD-83",
        "MD87" to "MD-87",
        "MD88" to "MD-88",
        "MD90" to "MD-90",
    )

    byMaker(
        "Douglas",
        "DC3" to "DC-3",
        "DC6" to "DC-6",
    )

    // ── Embraer: turboprops, ERJ, E-Jet, E2, business jets ──
    byMaker(
        "Embraer",
        "E110" to "EMB 110 Bandeirante",
        "E120" to "EMB 120 Brasília",
        "E135" to "ERJ 135",
        "E140" to "ERJ 140",
        "E145" to "ERJ 145",
        "E45X" to "ERJ 145XR",
        "E35L" to "Legacy 600/650",
        "E170" to "E170",
        "E75S" to "E175 (short wing)",
        "E75L" to "E175 (long wing)",
        "E190" to "E190",
        "E195" to "E195",
        "E275" to "E175-E2",
        "E290" to "E190-E2",
        "E295" to "E195-E2",
        "E50P" to "Phenom 100",
        "E55P" to "Phenom 300",
        "E545" to "Praetor 500 (Legacy 450)",
        "E550" to "Praetor 600 (Legacy 500)",
    )

    byMaker(
        "Bombardier",
        "CRJ1" to "CRJ100",
        "CRJ2" to "CRJ200",
        "CRJ7" to "CRJ700",
        "CRJ9" to "CRJ900",
        "CRJX" to "CRJ1000",
        "CL30" to "Challenger 300",
        "CL35" to "Challenger 350",
        "CL60" to "Challenger 600 series",
        "GLEX" to "Global Express / 6000",
        "GL5T" to "Global 5000",
        "GL7T" to "Global 7500",
    )

    // Kept as "Learjet" rather than Bombardier: the older airframes predate the takeover
    // and everyone says Learjet anyway.
    byMaker(
        "Learjet",
        "LJ25" to "25",
        "LJ31" to "31",
        "LJ35" to "35",
        "LJ40" to "40",
        "LJ45" to "45",
        "LJ55" to "55",
        "LJ60" to "60",
        "LJ70" to "70",
        "LJ75" to "75",
    )

    byMaker(
        "De Havilland Canada",
        "DHC1" to "DHC-1 Chipmunk",
        "DHC2" to "DHC-2 Beaver",
        "DHC3" to "DHC-3 Otter",
        "DHC6" to "DHC-6 Twin Otter",
        "DHC7" to "DHC-7 Dash 7",
        "DH8A" to "Dash 8-100",
        "DH8B" to "Dash 8-200",
        "DH8C" to "Dash 8-300",
        "DH8D" to "Dash 8-400",
    )

    byMaker(
        "ATR",
        "AT43" to "42-300",
        "AT45" to "42-500",
        "AT46" to "42-600",
        "AT72" to "72-200",
        "AT75" to "72-500",
        "AT76" to "72-600",
    )

    byMaker(
        "Fokker",
        "F27" to "F27 Friendship",
        "F28" to "F28 Fellowship",
        "F50" to "50",
        "F70" to "70",
        "F100" to "100",
    )

    byMaker(
        "Saab",
        "SF34" to "340",
        "SB20" to "2000",
    )

    byMaker(
        "British Aerospace",
        "B461" to "146-100",
        "B462" to "146-200",
        "B463" to "146-300",
        "JS31" to "Jetstream 31",
        "JS32" to "Jetstream 32",
        "JS41" to "Jetstream 41",
        "ATP" to "ATP",
    )

    byMaker(
        "Avro",
        "RJ70" to "RJ70",
        "RJ85" to "RJ85",
        "RJ1H" to "RJ100",
    )

    // H25A covers the 125-1/-400/-600/-700, built before the Hawker brand existed on its
    // own; it gets its own maker so [aircraftManufacturer] does not report "Hawker" with
    // "Siddeley" stranded in the model half.
    byMaker("Hawker Siddeley", "H25A" to "HS.125")

    byMaker(
        "Hawker",
        "H25B" to "800",
        "H25C" to "1000",
        "HA4T" to "4000",
    )

    byMaker("BAE Systems", "HAWK" to "Hawk")

    // ── Cessna: pistons, Caravans, twins, then the Citation line ──
    byMaker(
        "Cessna",
        "C150" to "150",
        "C152" to "152",
        "C162" to "162 Skycatcher",
        "C172" to "172 Skyhawk",
        "C177" to "177 Cardinal",
        "C182" to "182 Skylane",
        "C185" to "185 Skywagon",
        "C206" to "206 Stationair",
        "C207" to "207 Skywagon",
        "C208" to "208 Caravan",
        "C210" to "210 Centurion",
        "C310" to "310",
        "C337" to "337 Skymaster",
        "C340" to "340",
        "C402" to "402",
        "C404" to "404 Titan",
        "C414" to "414 Chancellor",
        "C421" to "421 Golden Eagle",
        "C425" to "425 Conquest I",
        "C441" to "441 Conquest II",
        "C500" to "Citation I",
        "C501" to "Citation I/SP",
        "C510" to "Citation Mustang",
        "C525" to "Citation CJ1",
        "C25A" to "Citation CJ2",
        "C25B" to "Citation CJ3",
        "C25C" to "Citation CJ4",
        "C25M" to "Citation M2",
        "C550" to "Citation II",
        "C551" to "Citation II/SP",
        "C560" to "Citation V / Ultra / Encore",
        "C56X" to "Citation Excel / XLS",
        "C650" to "Citation III / VI / VII",
        "C680" to "Citation Sovereign",
        "C68A" to "Citation Latitude",
        "C700" to "Citation Longitude",
        "C750" to "Citation X",
    )

    byMaker("Reims", "F406" to "F406 Caravan II")

    byMaker(
        "Piper",
        "PA18" to "PA-18 Super Cub",
        "PA23" to "PA-23 Apache",
        "PA27" to "PA-23-250 Aztec",
        "PA24" to "PA-24 Comanche",
        "PA25" to "PA-25 Pawnee",
        "P28A" to "PA-28 Cherokee / Archer",
        "P28R" to "PA-28R Arrow",
        "P28T" to "PA-28RT Turbo Arrow IV",
        "PA31" to "PA-31 Navajo",
        "PA32" to "PA-32 Cherokee Six",
        "P32R" to "PA-32R Saratoga",
        "PA34" to "PA-34 Seneca",
        "PA38" to "PA-38 Tomahawk",
        "PA44" to "PA-44 Seminole",
        "PA46" to "PA-46 Malibu",
        "P46T" to "PA-46 Meridian / M500",
        "PAY2" to "PA-31T Cheyenne II",
        "PAY3" to "PA-42 Cheyenne III",
    )

    byMaker(
        "Beechcraft",
        "BE18" to "Model 18",
        "BE23" to "Musketeer / Sundowner",
        "BE24" to "Sierra",
        "BE33" to "Debonair",
        "BE35" to "Bonanza 35",
        "BE36" to "Bonanza 36",
        "BE55" to "Baron 55",
        "BE58" to "Baron 58",
        "BE60" to "Duke",
        "BE76" to "Duchess",
        "BE77" to "Skipper",
        "BE99" to "99 Airliner",
        "BE9L" to "King Air 90",
        "BE10" to "King Air 100",
        "BE20" to "King Air 200",
        "BE30" to "King Air 300",
        "B350" to "King Air 350",
        "B190" to "1900D",
        "BE40" to "Beechjet 400 / Hawker 400XP",
        "PRM1" to "Premier I",
        "T6" to "T-6 Texan II",
    )

    byMaker(
        "Cirrus",
        "SR20" to "SR20",
        "SR22" to "SR22",
        "S22T" to "SR22T",
        "SF50" to "SF50 Vision Jet",
    )

    byMaker(
        "Diamond",
        "DA20" to "DA20 Katana",
        "DV20" to "DV20 Katana",
        "DA40" to "DA40 Diamond Star",
        "DA42" to "DA42 Twin Star",
        "DA50" to "DA50 RG",
        "DA62" to "DA62",
        "DIMO" to "HK36 Super Dimona",
    )

    byMaker(
        "Mooney",
        "M20P" to "M20",
        "M20T" to "M20 Turbo",
    )

    byMaker("Robin", "DR40" to "DR400")

    byMaker(
        "Grob",
        "G103" to "G103 Twin Astir",
        "G109" to "G109",
        "G115" to "G115 Tutor",
    )

    byMaker("Scheibe", "SF25" to "SF-25 Falke")
    byMaker("Extra", "E300" to "EA-300")
    byMaker("Zlín", "Z142" to "Z-142")
    byMaker("Tecnam", "P06T" to "P2006T")
    byMaker("GippsAero", "GA8" to "GA8 Airvan")
    byMaker("Rockwell", "AC11" to "Commander 114")
    byMaker("Grumman American", "AA5" to "AA-5 Traveler / Cheetah / Tiger")
    byMaker("Piaggio", "P180" to "P.180 Avanti")

    byMaker(
        "Van's",
        "RV4" to "RV-4",
        "RV6" to "RV-6",
        "RV7" to "RV-7",
        "RV8" to "RV-8",
        "RV10" to "RV-10",
        "RV12" to "RV-12",
        "RV14" to "RV-14",
    )

    byMaker(
        "Pilatus",
        "PC6T" to "PC-6 Turbo Porter",
        "PC7" to "PC-7 Turbo Trainer",
        "PC9" to "PC-9",
        "PC12" to "PC-12",
        "PC21" to "PC-21",
        "PC24" to "PC-24",
    )

    byMaker(
        "Daher",
        "TBM7" to "TBM 700",
        "TBM8" to "TBM 850",
        "TBM9" to "TBM 900/940",
    )

    byMaker(
        "Socata",
        "TB10" to "TB-10 Tobago",
        "TB20" to "TB-20 Trinidad",
    )

    byMaker(
        "Dornier",
        "D228" to "228",
        "D328" to "328",
        "J328" to "328JET",
    )

    byMaker("Fairchild", "SW4" to "SA227 Metroliner")
    byMaker("Let", "L410" to "L-410 Turbolet")

    byMaker(
        "Antonov",
        "AN2" to "An-2",
        "AN12" to "An-12",
        "AN24" to "An-24",
        "AN26" to "An-26",
        "AN32" to "An-32",
        "AN72" to "An-72",
        "A124" to "An-124 Ruslan",
        "A225" to "An-225 Mriya",
    )

    byMaker(
        "Ilyushin",
        "IL62" to "Il-62",
        "IL76" to "Il-76",
        "IL96" to "Il-96",
    )

    byMaker(
        "Tupolev",
        "T134" to "Tu-134",
        "T154" to "Tu-154",
        "T204" to "Tu-204",
    )

    byMaker(
        "Yakovlev",
        "YK40" to "Yak-40",
        "YK42" to "Yak-42",
        "YK52" to "Yak-52",
    )

    byMaker("Sukhoi", "SU95" to "Superjet 100")
    byMaker("COMAC", "C919" to "C919")

    byMaker(
        "Lockheed",
        "L101" to "L-1011 TriStar",
        "C130" to "C-130 Hercules",
        "C5M" to "C-5M Super Galaxy",
        "P3" to "P-3 Orion",
    )

    byMaker(
        "Lockheed Martin",
        "C30J" to "C-130J Super Hercules",
        "F16" to "F-16 Fighting Falcon",
        "F35" to "F-35 Lightning II",
    )

    byMaker(
        "Dassault",
        "FA10" to "Falcon 10",
        "FA20" to "Falcon 20",
        "FA50" to "Falcon 50",
        "F900" to "Falcon 900",
        "F2TH" to "Falcon 2000",
        "FA6X" to "Falcon 6X",
        "FA7X" to "Falcon 7X",
        "FA8X" to "Falcon 8X",
        "AJET" to "Alpha Jet",
        "RFAL" to "Rafale",
    )

    byMaker(
        "Gulfstream",
        "GLF2" to "II",
        "GLF3" to "III",
        "GLF4" to "IV / G450",
        "GLF5" to "V",
        "GLF6" to "G650",
        "G150" to "G150",
        "G280" to "G280",
        "ASTR" to "G100 (IAI Astra)",
        "GALX" to "G200 (IAI Galaxy)",
    )

    byMaker("Honda", "HDJT" to "HA-420 HondaJet")
    byMaker("Eclipse", "EA50" to "500")
    byMaker("Transall", "C160" to "C-160")
    byMaker("CASA", "CN35" to "CN-235")
    byMaker("Aero", "L39" to "L-39 Albatros")
    byMaker("Panavia", "TOR" to "Tornado")
    byMaker("Eurofighter", "EUFI" to "Typhoon")
    byMaker("Northrop", "F5" to "F-5 Freedom Fighter")
    byMaker("Fairchild Republic", "A10" to "A-10 Thunderbolt II")
    byMaker("North American", "P51" to "P-51 Mustang")
    byMaker("Supermarine", "SPIT" to "Spitfire")
    byMaker("Junkers", "JU52" to "Ju 52")
    byMaker("NHIndustries", "NH90" to "NH90")

    // ── Helicopters (Airbus ones live in the Airbus block above) ──
    byMaker(
        "Bell",
        "B06" to "206 JetRanger",
        "B47G" to "47",
        "B212" to "212",
        "B222" to "222",
        "B230" to "230",
        "B407" to "407",
        "B412" to "412",
        "B427" to "427",
        "B429" to "429",
        "B430" to "430",
        "B505" to "505 Jet Ranger X",
        "UH1" to "UH-1 Iroquois",
    )

    byMaker(
        "Robinson",
        "R22" to "R22",
        "R44" to "R44",
        "R66" to "R66",
    )

    byMaker(
        "Leonardo",
        "A109" to "AW109",
        "A119" to "AW119 Koala",
        "A139" to "AW139",
        "A169" to "AW169",
        "A189" to "AW189",
        "EH10" to "AW101",
    )

    byMaker(
        "Sikorsky",
        "S61" to "S-61",
        "S64" to "S-64 Skycrane",
        "S70" to "S-70",
        "S76" to "S-76",
        "S92" to "S-92",
        "H60" to "UH-60 Black Hawk",
    )

    byMaker(
        "MD Helicopters",
        "H500" to "500 (Hughes 369)",
        "EXPL" to "902 Explorer",
    )

    byMaker("Schweizer", "H269" to "300 (Hughes 269)")

    byMaker(
        "Mil",
        "MI8" to "Mi-8",
        "MI24" to "Mi-24",
    )

    byMaker("Kamov", "KA32" to "Ka-32")
}

/** Every designator this table knows. Useful for grouping and for the table's own tests. */
val knownAircraftTypes: Set<String> get() = MODELS.keys

private fun lookup(icaoType: String?): AircraftModel? {
    val code = icaoType?.trim() ?: return null
    return if (code.isEmpty()) null else MODELS[code.uppercase()]
}

/** Full model name, e.g. `"B752"` → `"Boeing 757-200"`, or `null` for an unknown code. */
fun aircraftModelName(icaoType: String?): String? = lookup(icaoType)?.fullName

/** Manufacturer alone, e.g. `"DH8D"` → `"De Havilland Canada"`. */
fun aircraftManufacturer(icaoType: String?): String? = lookup(icaoType)?.manufacturer

/**
 * What the UI shows: the full name, else the bare designator (still informative), else a
 * placeholder for the many ADS-B returns that carry no type at all.
 */
fun aircraftModelOrType(icaoType: String?): String {
    val code = icaoType?.trim()
    if (code.isNullOrEmpty()) return "Unknown aircraft"
    val upper = code.uppercase()
    return MODELS[upper]?.fullName ?: upper
}
