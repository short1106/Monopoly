package de.aprillerngruppe.kalender;

import java.time.LocalDate;

/** Aprils Stimme: Spruch des Tages und Nerd-Facts (gleiche Liste wie in der Web-App). */
public final class Persona {
    private Persona() {
    }

    static final String[] SPRUECHE = {
            "wer nichts lernt, wird arm. das ist kein drama, das ist mathe.",
            "no cap, eine stunde heute spart dir drei panikstunden vor der klausur.",
            "motivation ist optional, disziplin nicht. hinsetzen, anfangen, fertig.",
            "dein zukünftiges ich schaut dir gerade zu. gib ihm keinen grund zum cringe.",
            "ich bin streng, weil ich will, dass ihr das packt. also los.",
            "lernen ist wie gym für den kopf. kein skip day.",
            "die klausur wartet nicht, bis du bock hast. sie kommt trotzdem.",
            "kleine schritte jeden tag schlagen eine nacht vor der klausur. immer.",
            "handy weg, heft auf. das ist der ganze trick, bestie.",
            "fehler sind daten. aus daten wird wissen. aus wissen wird abi.",
            "ihr seid nicht dumm, ihr seid nur noch nicht fertig mit üben.",
            "erst lernen, dann flexen. andersrum geht das schief.",
            "wer jetzt schwänzt, zahlt später zinsen. hohe zinsen.",
            "ich glaub an euch. deshalb lass ich euch auch nicht durchrutschen.",
            "es ist nicht zu spät, aber es wird langsam spät. also jetzt.",
            "stoff, den du heute wiederholst, musst du morgen nicht neu lernen. lowkey genial.",
            "ein plan ohne umsetzung ist nur ein hübscher kalender.",
    };

    static final String[] FACTS = {
            "nerd-fact: der shinkansen fährt seit 1964 und hatte bis heute keinen einzigen unfall mit todesopfern durch entgleisung oder kollision.",
            "nerd-fact: der längste eisenbahntunnel der welt ist der gotthard-basistunnel mit gut 57 kilometern.",
            "nerd-fact: die transsibirische eisenbahn ist über 9.000 kilometer lang und durchquert sieben zeitzonen.",
            "nerd-fact: die mallard hält seit 1938 den geschwindigkeitsrekord für dampfloks mit 203 km/h.",
            "nerd-fact: eine boeing 747 besteht aus ungefähr sechs millionen einzelteilen.",
            "nerd-fact: die concorde flog mit mach 2 und schaffte london nach new york in unter dreieinhalb stunden.",
            "nerd-fact: die blackbox im flugzeug ist eigentlich knallorange, damit man sie nach einem unfall findet.",
            "nerd-fact: ein knoten ist eine seemeile pro stunde, also 1,852 km/h.",
            "nerd-fact: große tanker brauchen bei voller fahrt mehrere kilometer, um zu stoppen.",
            "nerd-fact: der nord-ostsee-kanal ist die meistbefahrene künstliche wasserstraße der welt.",
            "nerd-fact: backbord ist links, steuerbord rechts, und nachts leuchtet backbord rot und steuerbord grün.",
            "nerd-fact: die wuppertaler schwebebahn fährt seit 1901 und ist damit eine der ältesten hängebahnen der welt.",
    };

    private static int index(String seed, int n) {
        return Math.floorMod(seed.hashCode(), n);
    }

    public static String spruch(LocalDate d) {
        return SPRUECHE[index("spruch:" + d, SPRUECHE.length)];
    }

    public static String fact(LocalDate d) {
        return FACTS[index("fact:" + d, FACTS.length)];
    }
}
