package com.fretka46.fDailyRewards.Core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tabulka majitele 12. 12. 2026: tlačítko na web nabízí jen to, co hráči chybí. */
class NabidkaTest {

    @Test
    void tabulkaMajitele() {
        assertEquals(Nabidka.KOMBO, Nabidka.pro(false, false), "nic: Premium + Login Pass");
        assertEquals(Nabidka.PREMIUM, Nabidka.pro(true, false), "jen Login Pass: Premium Pass");
        assertEquals(Nabidka.LOGIN, Nabidka.pro(false, true), "jen Premium Pass: Login Pass");
        assertEquals(Nabidka.PRODLOUZIT, Nabidka.pro(true, true), "oba: Prodloužit passy");
    }

    @Test
    void hracSJednimPassemNikdyNedostaneKombo() {
        assertNotEquals(Nabidka.KOMBO, Nabidka.pro(true, false));
        assertNotEquals(Nabidka.KOMBO, Nabidka.pro(false, true));
    }

    @Test
    void oknoDni() {
        assertArrayEquals(new int[]{9, 19}, Nabidka.okno(12, 31, 11), "dnešek čtvrtý zleva");
        assertArrayEquals(new int[]{1, 11}, Nabidka.okno(2, 31, 11), "začátek měsíce");
        assertArrayEquals(new int[]{21, 31}, Nabidka.okno(30, 31, 11), "konec měsíce");
        assertArrayEquals(new int[]{1, 28}, Nabidka.okno(5, 28, 40), "širší okno než měsíc");
    }
}
