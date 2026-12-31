package com.fretka46.fDailyRewards.Core;

import com.fretka46.fDailyRewards.Core.ClaimState.Reason;
import com.fretka46.fDailyRewards.Storage.Database;
import com.fretka46.fDailyRewards.Storage.Database.Source;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Jediná vstupní brána pro stav a zápis claimů. Žádný jiný kód nesmí odvozovat stav z databáze zvlášť.
 * Zápisové metody jen zapisují do DB; spouštění příkazů odměn zůstává na volajícím (potřebuje server).
 */
public final class RewardService {
    private record Cached<T>(Instant at, LocalDate date, T value) {}

    /** Výsledek {@code giftnext}: {@code day > 0} = zapsáno, jinak {@code reason} říká proč ne. */
    public record GiftResult(int day, Reason reason) {
        public boolean ok() {
            return day > 0;
        }
    }

    private final Database db;
    private final TimeService time;
    private final Supplier<RewardCatalog> catalog;
    private final PassService pass;
    private final IntSupplier cacheMillis;
    private final Consumer<YearMonth> monthSeen;
    private final Supplier<AntiAlt.Settings> antiAlt;
    private final Map<UUID, Cached<ClaimState>> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Cached<PassService.Info>> passCache = new ConcurrentHashMap<>();
    private final Map<UUID, Cached<Boolean>> loginCache = new ConcurrentHashMap<>();
    private final Map<UUID, Cached<List<Integer>>> dosazitelneCache = new ConcurrentHashMap<>();

    /**
     * @param monthSeen zavolá se s měsícem odměn před každým vyhodnocením (plugin podle něj přepne soubor odměn
     *                  po přechodu měsíce); {@code m -> {}} = nic
     */
    public RewardService(Database db, TimeService time, Supplier<RewardCatalog> catalog, PassService pass, IntSupplier cacheMillis,
                         Consumer<YearMonth> monthSeen) {
        this(db, time, catalog, pass, cacheMillis, monthSeen, () -> AntiAlt.Settings.OFF);
    }

    /** @param antiAlt nastavení brány proti altům (čte se při každém vyzvednutí, funguje s reloadem) */
    public RewardService(Database db, TimeService time, Supplier<RewardCatalog> catalog, PassService pass, IntSupplier cacheMillis,
                         Consumer<YearMonth> monthSeen, Supplier<AntiAlt.Settings> antiAlt) {
        this.antiAlt = antiAlt;
        this.db = db;
        this.time = time;
        this.catalog = catalog;
        this.pass = pass;
        this.cacheMillis = cacheMillis;
        this.monthSeen = monthSeen;
    }

    public TimeService time() {
        return time;
    }

    public PassService pass() {
        return pass;
    }

    public RewardCatalog catalog() {
        return catalog.get();
    }

    /** Hodnota s krátkou cache; platí jen ve stejném dni odměn. */
    private <T> T cached(Map<UUID, Cached<T>> map, UUID uuid, Function<UUID, T> load) {
        Instant now = time.now();
        LocalDate date = time.rewardDate(now);
        Cached<T> c = map.get(uuid);
        if (c != null && c.date.equals(date) && now.toEpochMilli() - c.at.toEpochMilli() < cacheMillis.getAsInt()) return c.value;
        T v = load.apply(uuid);
        map.put(uuid, new Cached<>(now, date, v));
        return v;
    }

    /** Stav s krátkou cache (pro PlaceholderAPI, které se volá často). */
    public ClaimState evaluate(UUID uuid) {
        return cached(cache, uuid, this::evaluateFresh);
    }

    /** Stav bez cache: vždy pro rozhodnutí o zápisu (klik, giftnext, unlock). */
    public ClaimState evaluateFresh(UUID uuid) {
        Instant now = time.now();
        YearMonth month = time.month(now);
        monthSeen.accept(month);
        return RewardEngine.evaluate(catalog.get(), time, now, input(uuid, month));
    }

    private RewardEngine.Input input(UUID uuid, YearMonth month) {
        return new RewardEngine.Input(db.claimedDays(uuid, month), db.lastCooldownClaim(uuid), pass.isActive(uuid));
    }

    /** Dny, které hráč tento měsíc ještě stihne vyzvednout, s krátkou cache (viz {@link RewardEngine#dosazitelneDny}). */
    public List<Integer> dosazitelneDny(UUID uuid) {
        return cached(dosazitelneCache, uuid, u -> {
            Instant now = time.now();
            YearMonth month = time.month(now);
            monthSeen.accept(month);
            return RewardEngine.dosazitelneDny(catalog.get(), time, now, input(u, month));
        });
    }

    /** Login Pass s krátkou cache (placeholdery {@code vip_*}). */
    public PassService.Info passInfo(UUID uuid) {
        return cached(passCache, uuid, pass::info);
    }

    /** Zda hráč dnes dostal Premium Pass bonus za login, s krátkou cache. */
    public boolean loginBonusToday(UUID uuid) {
        return cached(loginCache, uuid, u -> db.hasLoggedIn(u, time.today()));
    }

    public void invalidate(UUID uuid) {
        cache.remove(uuid);
        passCache.remove(uuid);
        loginCache.remove(uuid);
        dosazitelneCache.remove(uuid);
    }

    public void invalidateAll() {
        cache.clear();
        passCache.clear();
        loginCache.clear();
        dosazitelneCache.clear();
    }

    /** Běžné vyzvednutí hráčem bez brány proti altům. Při {@link Reason#OK} je den už zapsaný (zdroj claim). */
    public Reason claim(UUID uuid, int day) {
        return claim(uuid, day, null);
    }

    public AntiAlt.Settings antiAlt() {
        AntiAlt.Settings s = antiAlt.get();
        return s == null ? AntiAlt.Settings.OFF : s;
    }

    /**
     * Běžné vyzvednutí hráčem s branou proti altům ({@code ctx} null nebo vypnutá brána = stejné jako dřív, nic se
     * nečte ani nezapisuje). Brána se ptá až ve chvíli, kdy by vyzvednutí jinak prošlo, takže zamítnutí z jiného
     * důvodu (už vyzvednuto, VIP…) má přednost a nespotřebuje místo v limitu IP.
     */
    public Reason claim(UUID uuid, int day, AntiAlt.Context ctx) {
        ClaimState s = evaluateFresh(uuid);
        Reason r = s.reasonForDay(day, catalog.get());
        if (r != Reason.OK) return r;
        AntiAlt.Settings gate = ctx == null || ctx.bypass() ? AntiAlt.Settings.OFF : antiAlt();
        if (gate.playtimeOn() && ctx.playedMinutes() < gate.minPlaytimeMinutes()) return Reason.PLAYTIME;
        String ipHash = gate.ipLimitOn() ? ctx.ipHash() : null;
        boolean reserved = false;
        if (ipHash != null) {
            Database.IpReservation res = db.tryReserveIpClaim(ipHash, s.rewardDate(), uuid, gate.maxAccountsPerIp());
            if (res == Database.IpReservation.FULL) return Reason.IP_LIMIT;
            reserved = res == Database.IpReservation.NEW;
        }
        if (!db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), day, Source.CLAIM)) {
            if (reserved) db.releaseIpClaim(ipHash, s.rewardDate(), uuid);
            return Reason.ALREADY_CLAIMED;
        }
        invalidate(uuid);
        return Reason.OK;
    }

    /** Výsledek hromadného vyzvednutí VIP dní; {@code days} jsou zapsané a mají se předat. */
    public record BulkClaim(Reason reason, List<Integer> days) {}

    /**
     * Všechny uplynulé VIP dny najednou (tlačítko „Vyzvednout vše zpětně“). Zapisují se jako {@code unlock}, takže
     * nezaberou dnešní běžné vyzvednutí. Brána proti altům platí stejně jako u {@link #claim}.
     */
    public BulkClaim claimMissedVip(UUID uuid, AntiAlt.Context ctx) {
        ClaimState s = evaluateFresh(uuid);
        if (!s.pass()) return new BulkClaim(Reason.VIP_ONLY, List.of());
        if (s.missedVip().isEmpty()) return new BulkClaim(Reason.ALREADY_CLAIMED, List.of());
        AntiAlt.Settings gate = ctx == null || ctx.bypass() ? AntiAlt.Settings.OFF : antiAlt();
        if (gate.playtimeOn() && ctx.playedMinutes() < gate.minPlaytimeMinutes()) return new BulkClaim(Reason.PLAYTIME, List.of());
        String ipHash = gate.ipLimitOn() ? ctx.ipHash() : null;
        boolean reserved = false;
        if (ipHash != null) {
            Database.IpReservation res = db.tryReserveIpClaim(ipHash, s.rewardDate(), uuid, gate.maxAccountsPerIp());
            if (res == Database.IpReservation.FULL) return new BulkClaim(Reason.IP_LIMIT, List.of());
            reserved = res == Database.IpReservation.NEW;
        }
        List<Integer> done = new ArrayList<>();
        for (int d : s.missedVip())
            if (db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), d, Source.UNLOCK)) done.add(d);
        if (done.isEmpty() && reserved) db.releaseIpClaim(ipHash, s.rewardDate(), uuid);
        invalidate(uuid);
        return new BulkClaim(done.isEmpty() ? Reason.ALREADY_CLAIMED : Reason.OK, done);
    }

    /**
     * Zda by brána hráče teď odmítla (bez zápisu). Pro připomínky: hráči, kterého brána blokuje, se nepřipomíná.
     * {@code null} = brána by nezasáhla.
     */
    public Reason gateWouldDeny(UUID uuid, AntiAlt.Context ctx) {
        if (ctx == null || ctx.bypass()) return null;
        AntiAlt.Settings gate = antiAlt();
        if (gate.playtimeOn() && ctx.playedMinutes() < gate.minPlaytimeMinutes()) return Reason.PLAYTIME;
        if (gate.ipLimitOn() && ctx.ipHash() != null
                && db.ipClaimFull(ctx.ipHash(), time.today(), uuid, gate.maxAccountsPerIp())) return Reason.IP_LIMIT;
        return null;
    }

    /**
     * Další den k vyzvednutí podle {@link #evaluateFresh}, bez cooldownu. V režimu {@link GiftMode#CATCHUP} jen den,
     * který už kalendářně nastal (zameškaný); {@link GiftMode#ANY} dá i den dopředu. Dává vždy nejstarší den
     * ({@code oldestDay}), i když si hráč s Passem může sám předběhnout na VIP den.
     */
    public GiftResult reserveNextGift(UUID uuid, GiftMode mode) {
        ClaimState s = evaluateFresh(uuid);
        int day = s.oldestDay();
        if (day == 0) return new GiftResult(0, s.reason());
        if (mode == GiftMode.CATCHUP && day > s.rewardDate().getDayOfMonth()) return new GiftResult(0, Reason.NOT_YET);
        if (!db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), day, Source.GIFT))
            return new GiftResult(0, Reason.ALREADY_CLAIMED);
        invalidate(uuid);
        return new GiftResult(day, Reason.OK);
    }

    /** Konkrétní den jako dárek. {@link Reason#OK} = zapsáno. */
    public Reason reserveGiftDay(UUID uuid, int day) {
        ClaimState s = evaluateFresh(uuid);
        RewardCatalog cat = catalog.get();
        if (!cat.has(day)) return Reason.UNKNOWN_DAY;
        if (s.claimedDays().contains(day)) return Reason.ALREADY_CLAIMED;
        if (cat.isVip(day) && !s.pass()) return Reason.VIP_ONLY;
        if (!db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), day, Source.GIFT)) return Reason.ALREADY_CLAIMED;
        invalidate(uuid);
        return Reason.OK;
    }

    /** Označí den jako vyzvednutý bez dopadu na cooldown (oprava DB). */
    public Reason markDay(UUID uuid, int day) {
        ClaimState s = evaluateFresh(uuid);
        if (!catalog.get().has(day)) return Reason.UNKNOWN_DAY;
        if (!db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), day, Source.UNLOCK)) return Reason.ALREADY_CLAIMED;
        invalidate(uuid);
        return Reason.OK;
    }

    /** Zapíše (zdroj unlock) a vrátí dny zameškané do dneška, které hráč smí; nejvýš {@code max} dní. */
    public List<Integer> unlockMissed(UUID uuid, int max) {
        ClaimState s = evaluateFresh(uuid);
        List<Integer> missed = RewardEngine.missedDays(catalog.get(), s.rewardDate(), s.claimedDays(), s.pass());
        List<Integer> done = new ArrayList<>();
        for (int d : missed) {
            if (done.size() >= max) break;
            if (db.tryInsertClaim(uuid, YearMonth.from(s.rewardDate()), s.rewardDate(), d, Source.UNLOCK)) done.add(d);
        }
        invalidate(uuid);
        return done;
    }

    public int resetDay(UUID uuid, int day) {
        int n = db.deleteClaim(uuid, time.month(time.now()), day);
        invalidate(uuid);
        return n;
    }
}
