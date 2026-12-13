package com.fretka46.fDailyRewards.Storage;

import java.util.List;

/**
 * Sekce {@code vyloha} měsíčního souboru: banner dialogu denních odměn (síň se třemi podstavci) a popisky pod ním.
 * Glyfy banneru generuje {@code skripty/denni_odmeny_dialog_pack.py} (font {@code thecivia:denni_odmeny}).
 *
 * @param banner     dva znaky (levá a pravá půlka 224 px) pro hráče bez Login Passu
 * @param bannerPass dva znaky pro hráče s Login Passem (zelená záře)
 */
public record MonthVyloha(String banner, String bannerPass, List<Polozka> polozky) {
    public static final MonthVyloha EMPTY = new MonthVyloha("", "", List.of());

    /**
     * @param x     střed podstavce od levého okraje banneru (px, 0–448)
     * @param dny   dny, ve kterých se položka dává (sada zbroje po dílech)
     * @param popis řádky tooltipu (MiniMessage)
     */
    public record Polozka(String ikonka, String nazev, String typ, int x, List<Integer> dny, List<String> popis) {
        public Polozka {
            dny = List.copyOf(dny);
            popis = List.copyOf(popis);
        }
    }

    public MonthVyloha {
        polozky = List.copyOf(polozky);
    }

    public boolean prazdna() {
        return banner.length() < 2;
    }
}
