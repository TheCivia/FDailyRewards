package com.fretka46.fDailyRewards.Core;

import com.fretka46.fDailyRewards.Core.ClaimState.DayState;
import com.fretka46.fDailyRewards.Core.ClaimState.Reason;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Čistá logika bez I/O: jediný zdroj pravdy o tom, co hráč může vyzvednout.
 *
 * <p>Pravidla (zachovávají původní chování pluginu):
 * <ul>
 *   <li>Další den = nejnižší nevyzvednutý den; hráč bez Passu přeskakuje VIP dny.</li>
 *   <li>Běžný den se dá vyzvednout nejvýš jednou za den odměn (cooldown se počítá jen z claimů se zdrojem
 *       {@code claim}, ne z {@code gift}/{@code unlock}).</li>
 *   <li>Hráč bez Passu čeká o den déle, když by mu předcházel (přeskočený) VIP den.</li>
 *   <li>VIP den s Passem jde vyzvednout kdykoliv (cooldown se na něj nevztahuje).</li>
 *   <li>Když běžný den na řadě čeká na zítřek, hráč s Passem mezitím vyzvedne uplynulé VIP dny od nejstaršího
 *       (Pass koupený na konci měsíce by jinak VIP dny nestihl).</li>
 *   <li>Den nelze vyzvednout před kalendářním dnem odměn (den 12 nejdřív 12.) ani nad délku měsíce.</li>
 * </ul>
 */
public final class RewardEngine {
    private RewardEngine() {}

    /**
     * @param claimedDays dny vyzvednuté v aktuálním měsíci odměn
     * @param lastClaimDate datum posledního claimu se zdrojem {@code claim} (kdykoliv v historii), nebo null
     */
    public record Input(Set<Integer> claimedDays, LocalDate lastClaimDate, boolean pass) {}

    public static ClaimState evaluate(RewardCatalog catalog, TimeService time, Instant now, Input in) {
        LocalDate today = time.rewardDate(now);
        YearMonth month = YearMonth.from(today);
        int len = month.lengthOfMonth();
        TreeSet<Integer> sorted = new TreeSet<>(in.claimedDays());
        Set<Integer> claimed = Collections.unmodifiableSet(sorted);
        boolean pass = in.pass();

        int nextDay = 0;
        boolean vipBlocksOnly = false;
        for (var e : catalog.days().entrySet()) {
            int d = e.getKey();
            if (d > len || claimed.contains(d)) continue;
            if (e.getValue() && !pass) {
                vipBlocksOnly = true;
                continue;
            }
            nextDay = d;
            break;
        }

        boolean canClaim = false;
        Reason reason;
        Instant availableAt = null;
        int waitDays = 0;
        if (nextDay == 0) {
            reason = vipBlocksOnly ? Reason.VIP_ONLY_REMAINING : Reason.ALL_CLAIMED;
        } else if (nextDay > today.getDayOfMonth()) {
            reason = Reason.NOT_YET;
            Instant calendar = time.startOf(month.atDay(nextDay));
            LocalDate cooldownEnd = catalog.isVip(nextDay) || in.lastClaimDate() == null ? null
                    : in.lastClaimDate().plusDays(gap(catalog, nextDay, pass, claimed));
            Instant cooldown = cooldownEnd == null ? null : time.startOf(cooldownEnd);
            availableAt = cooldown != null && cooldown.isAfter(calendar) ? cooldown : calendar;
        } else if (catalog.isVip(nextDay)) {
            canClaim = true;
            reason = Reason.OK;
        } else {
            int gap = gap(catalog, nextDay, pass, claimed);
            long since = in.lastClaimDate() == null ? Long.MAX_VALUE
                    : Math.max(0, ChronoUnit.DAYS.between(in.lastClaimDate(), today));
            if (since >= gap) {
                canClaim = true;
                reason = Reason.OK;
            } else {
                waitDays = (int) (gap - since);
                reason = gap == 2 ? Reason.VIP_COOLDOWN : Reason.ALREADY_CLAIMED_TODAY;
                availableAt = time.startOf(today.plusDays(waitDays));
            }
        }

        // běžný den čeká na zítřek: s Passem jde zatím vyzvednout nejstarší uplynulý VIP den
        int oldestDay = nextDay;
        int oldestWait = waitDays;
        if (pass && waitDays > 0) {
            int vip = missedVip(catalog, today, claimed);
            if (vip > 0) {
                nextDay = vip;
                canClaim = true;
                reason = Reason.OK;
                availableAt = null;
            }
        }

        Map<Integer, DayState> days = new LinkedHashMap<>();
        int maxClaimed = sorted.isEmpty() ? 0 : sorted.last();
        for (var e : catalog.days().entrySet()) {
            int d = e.getKey();
            DayState s;
            if (claimed.contains(d)) s = DayState.CLAIMED;
            else if (e.getValue() && !pass) s = DayState.LOCKED_VIP;
            else if (d == nextDay) {
                if (canClaim) s = (e.getValue() && (maxClaimed > d || d != oldestDay)) ? DayState.SKIPPED_VIP_NOW_CLAIMABLE : DayState.CLAIMABLE;
                else s = waiting(waitDays);
            } else if (d == oldestDay) s = waiting(oldestWait);
            else s = DayState.FUTURE;
            days.put(d, s);
        }

        boolean claimedToday = in.lastClaimDate() != null && in.lastClaimDate().equals(today);
        int missed = missedDays(catalog, today, claimed, pass).size();
        return new ClaimState(today, len, pass, nextDay, canClaim, reason, Collections.unmodifiableMap(days), claimed,
                maxClaimed, claimedToday, missed, availableAt, oldestDay);
    }

    private static DayState waiting(int days) {
        return days == 1 ? DayState.WAITING_TOMORROW : days == 2 ? DayState.WAITING_2_DAYS : DayState.FUTURE;
    }

    /** Nejstarší nevyzvednutý VIP den do dneška včetně, 0 = žádný. */
    private static int missedVip(RewardCatalog catalog, LocalDate today, Set<Integer> claimed) {
        for (int d : missedDays(catalog, today, claimed, true)) if (catalog.isVip(d)) return d;
        return 0;
    }

    /**
     * Kolik dní odměn musí uplynout od posledního claimu: 2, když hráč bez Passu přeskočil VIP den těsně před
     * {@code day} (ne když ho dřív s Passem vyzvedl), jinak 1.
     */
    private static int gap(RewardCatalog catalog, int day, boolean pass, Set<Integer> claimed) {
        boolean skippedVip = !pass && catalog.has(day - 1) && catalog.isVip(day - 1) && !claimed.contains(day - 1);
        return skippedVip ? 2 : 1;
    }

    /**
     * Dny, které hráč do konce měsíce ještě stihne vyzvednout, když ode dneška přijde každý den (s čekáním za přeskočený VIP den).
     * Počítá se stejnými pravidly jako skutečné vyzvednutí, takže propadlé dny v seznamu nejsou.
     */
    public static List<Integer> dosazitelneDny(RewardCatalog catalog, TimeService time, Instant now, Input in) {
        List<Integer> out = new ArrayList<>();
        Set<Integer> claimed = new TreeSet<>(in.claimedDays());
        LocalDate last = in.lastClaimDate(), day = time.rewardDate(now);
        YearMonth month = YearMonth.from(day);
        while (YearMonth.from(day).equals(month)) {
            ClaimState s = evaluate(catalog, time, time.startOf(day), new Input(claimed, last, in.pass()));
            if (s.nextDay() == 0) break;
            if (s.canClaimNow()) {
                out.add(s.nextDay());
                claimed.add(s.nextDay());
                last = day; // VIP den jde vyzvednout hned po jiném, proto se tentýž den zkouší znovu
            } else day = day.plusDays(1);
        }
        return out;
    }

    /** Zameškané dny, které hráč smí dostat: nevyzvednuté, do dnešního dne včetně, VIP jen s Passem. */
    public static List<Integer> missedDays(RewardCatalog catalog, LocalDate today, Set<Integer> claimed, boolean pass) {
        int limit = Math.min(today.getDayOfMonth(), YearMonth.from(today).lengthOfMonth());
        List<Integer> out = new ArrayList<>();
        for (var e : catalog.days().entrySet()) {
            int d = e.getKey();
            if (d > limit || claimed.contains(d) || (e.getValue() && !pass)) continue;
            out.add(d);
        }
        return out;
    }
}
