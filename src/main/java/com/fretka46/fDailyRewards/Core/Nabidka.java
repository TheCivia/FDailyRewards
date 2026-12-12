package com.fretka46.fDailyRewards.Core;

/**
 * Co nabízí tlačítko na web v dialogu denních odměn (majitel 12. 12. 2026): hráč s jedním passem nikdy nedostane
 * kombo, protože by ten pass kupoval podruhé. S oběma passy vede tlačítko na prodloužení ve VIP dialogu.
 */
public enum Nabidka {
    /** nic nemá: Premium + Login Pass (balíček doublepass) */
    KOMBO,
    /** má jen Login Pass: Premium Pass */
    PREMIUM,
    /** má jen Premium Pass: Login Pass */
    LOGIN,
    /** má oba: Prodloužit passy (VIP dialog) */
    PRODLOUZIT;

    public static Nabidka pro(boolean login, boolean premium) {
        if (login && premium) return PRODLOUZIT;
        if (login) return PREMIUM;
        if (premium) return LOGIN;
        return KOMBO;
    }

    /** id v configu (dialog.obchod.&lt;id&gt;) a v analytice */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Okno dní kolem dneška na hlavní obrazovce: {@code sirka} dní, dnešek je čtvrtý zleva, okno nepřeteče
     * přes začátek ani konec měsíce. Vrací {od, do} včetně.
     */
    public static int[] okno(int dnes, int delkaMesice, int sirka) {
        int n = Math.max(1, Math.min(sirka, delkaMesice));
        int od = Math.max(1, dnes - 3);
        if (od + n - 1 > delkaMesice) od = delkaMesice - n + 1;
        return new int[]{od, od + n - 1};
    }
}
