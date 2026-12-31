package com.fretka46.fDailyRewards.UI;

import com.fretka46.fDailyRewards.Core.Analytika;
import com.fretka46.fDailyRewards.Core.AntiAlt;
import com.fretka46.fDailyRewards.Core.ClaimState;
import com.fretka46.fDailyRewards.Core.ClaimState.DayState;
import com.fretka46.fDailyRewards.Core.ClaimState.Reason;
import com.fretka46.fDailyRewards.Core.Nabidka;
import com.fretka46.fDailyRewards.Core.PassService;
import com.fretka46.fDailyRewards.Core.RewardService;
import com.fretka46.fDailyRewards.FDailyRewards;
import com.fretka46.fDailyRewards.Storage.ConfigManager;
import com.fretka46.fDailyRewards.Storage.DailyRewardDay;
import com.fretka46.fDailyRewards.Storage.Database;
import com.fretka46.fDailyRewards.Storage.MonthVyloha;
import com.fretka46.fDailyRewards.Utils.AntiAltGate;
import com.fretka46.fDailyRewards.Utils.Log;
import com.fretka46.fDailyRewards.Utils.Messages;
import com.fretka46.fDailyRewards.Utils.RewardActions;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dialog denních odměn s prémiovou výlohou (vault Projekty/FDailyRewards/NAVRH-daily-dialog-2026-12-12).
 *
 * <p>Hlavní obrazovka: nadpis, řádek měsíce, banner měsíce (mazlíček, zbroj, skin na podstavcích), dvě cesty (zdarma
 * a Login Pass) v okně dní kolem dneška, stav obou passů, tlačítka Vyzvednout, Celý měsíc, nabídka passu, Zavřít.
 * Druhá obrazovka Celý měsíc: tři dráhy přes celý měsíc (zdarma, Login Pass, Aura z Premium Passu).
 *
 * <p>Stav dní čte jen z {@code RewardService.evaluateFresh} (stejně jako chest menu), takže dialog a klik nemůžou
 * nesouhlasit. Grafika je ve fontu {@code thecivia:denni_odmeny} (skripty/denni_odmeny_dialog_pack.py), pozadí
 * dělá shader přes font {@code thecivia:denni_odmeny_pozadi}. Prvky v těle se kladou od středu řádku: řádek má
 * změřenou šířku 0 (mezery ±2^k), takže ho klient nezalomí ani neposune.
 *
 * <p>Navigace je bezstavová akce {@code fdailyrewards:daily/<cíl>}, server ji ověřuje. Kliky v textu těla jdou,
 * tooltip v rámečku packu jen v těle (tlačítka mají vanilla tooltip).
 */
public final class DailyDialog implements Listener {

    static final String NS = "fdailyrewards";
    static final String PREFIX = "daily/";
    private static final TextColor KOSTENA = TextColor.color(0xF4EBDD);
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String TECKA = " <#a8a8a8>·</#a8a8a8> ";
    private static final String MYS = "<!shadow><white>仾</white></!shadow>";
    /** šířka těla (o kousek víc než banner, jinak by ho klient zalomil) */
    private static final int SIRKA_TELA = 456;
    private static final int SIRKA_TIPU = 228;
    private static final int TLACITKO = 216;

    // kódy glyfů ve fontu thecivia:denni_odmeny (denni_odmeny_dialog_pack.py)
    private static final Map<String, Character> DEN = Map.of(
            "zdarma/vyzvednuto", '', "zdarma/dnes", '', "zdarma/budouci", '', "zdarma/prazdna", '',
            "pass/vyzvednuto", '', "pass/dnes", '', "pass/budouci", '', "pass/zamceno", '',
            "pass/prazdna", '');
    private static final Map<String, Character> MINI = Map.ofEntries(
            Map.entry("zdarma/vyzvednuto", ''), Map.entry("zdarma/dnes", ''), Map.entry("zdarma/budouci", ''),
            Map.entry("zdarma/prazdna", ''), Map.entry("pass/vyzvednuto", ''), Map.entry("pass/dnes", ''),
            Map.entry("pass/budouci", ''), Map.entry("pass/zamceno", ''), Map.entry("pass/prazdna", ''),
            Map.entry("aura/ziskano", ''), Map.entry("aura/budouci", ''), Map.entry("aura/nedostupne", ''),
            Map.entry("aura/prazdna", ''));
    private static final char RAMECEK_LOGIN = '', RAMECEK_LOGIN_NE = '', RAMECEK_PREMIUM = '',
            RAMECEK_PREMIUM_NE = '', TLACITKO_ZLATE = '', ZAMEK = '', FAJFKA = '', DNES = '';
    private static final int SIRKA_RAMECKU = 212, SIRKA_ZLATEHO = 212;

    private static final Map<Integer, Integer> SIRKY = nactiSirky();
    private static final String[] MESICE = {"Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen",
            "Září", "Říjen", "Listopad", "Prosinec"};

    private final FDailyRewards plugin;
    /** odkud hráč dialog otevřel (drží se celou návštěvu, kvůli analytice) */
    private final Map<UUID, String> zdroje = new ConcurrentHashMap<>();

    public DailyDialog(FDailyRewards plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------ config

    private ConfigurationSection cfg() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("dialog");
        return s != null ? s : plugin.getConfig().createSection("dialog");
    }

    public boolean enabled() {
        return cfg().getBoolean("enabled", false);
    }

    private String font() {
        return cfg().getString("font", "thecivia:denni_odmeny");
    }

    private String fontPozadi() {
        return cfg().getString("font-pozadi", "thecivia:denni_odmeny_pozadi");
    }

    /** Text z dialog.texty s výchozí hodnotou z kódu (serverový config nové klíče sám nedoplní). */
    private String t(String klic, String vychozi) {
        return cfg().getString("texty." + klic, vychozi);
    }

    // ------------------------------------------------------------ otevření a kliky

    /** stranka: hlavni (výchozí) nebo mesic; zdroj: prikaz, npc, hologram, zprava, menu… (null = navigace v dialogu) */
    public void open(Player p, String stranka, String zdroj) {
        if (zdroj != null) zdroje.put(p.getUniqueId(), zdroj);
        String zd = zdroje.getOrDefault(p.getUniqueId(), "prikaz");
        Stav st;
        try {
            st = stav(p);
        } catch (Database.DbException ex) {
            Log.severe("Dialog denních odměn pro " + p.getName() + ": " + ex.getMessage());
            Messages.sendMessage(p, "<#ff002e>Chyba databáze, zkus to prosím za chvíli.");
            return;
        }
        boolean mesic = "mesic".equals(stranka);
        p.showDialog(mesic ? mesic(st) : hlavni(st));
        RewardActions.playSound(p, "sound_menu");
        if (zdroj != null) Analytika.track(p, "daily.open", "zdroj", zd, "login", st.login, "premium", st.premium);
        if (mesic) Analytika.track(p, "daily.mesic", "zdroj", zd);
        else if (!mereniKoupe() || st.nabidka == Nabidka.PRODLOUZIT)
            Analytika.track(p, "daily.nabidka", "predmet", st.nabidka.id(), "zdroj", zd);
        else Analytika.track(p, "daily.nabidka", "predmet", st.nabidka.id(), "zdroj", zd, "mereni", true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        zdroje.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent e) {
        Key k = e.getIdentifier();
        if (!k.namespace().equals(NS) || !k.value().startsWith(PREFIX)) return;
        if (!(e.getCommonConnection() instanceof PlayerGameConnection gc)) return;
        Player p = gc.getPlayer();
        String cil = k.value().substring(PREFIX.length());
        if (cil.length() > 40 || !cil.matches("[a-z0-9_/-]+")) return;
        if (Bukkit.isPrimaryThread()) klik(p, cil);
        else Bukkit.getScheduler().runTask(plugin, () -> klik(p, cil));
    }

    private void klik(Player p, String cil) {
        if (!p.isOnline()) return;
        String zd = zdroje.getOrDefault(p.getUniqueId(), "prikaz");
        switch (cil) {
            case "zavrit" -> {
                p.closeDialog();
                RewardActions.playSound(p, "sound_menu");
            }
            case "hlavni", "mesic" -> open(p, cil, null);
            case "vyzvednout" -> vyzvednout(p);
            case "vse" -> vyzvednoutVse(p);
            case "detail/login", "detail/premium" -> {
                String pass = cil.substring(7);
                Analytika.track(p, "daily.detail", "predmet", pass, "zdroj", zd);
                prikaz(p, cfg().getString("detail-" + pass + "-prikaz", "civiarankadmin vip %player% " + pass + " menu"));
            }
            case "prodlouzit" -> {
                Analytika.track(p, "daily.detail", "predmet", "prodlouzit", "zdroj", zd);
                prikaz(p, cfg().getString("prodlouzit-prikaz", "civiarankadmin vip %player% passy menu"));
            }
            case "web/zrusit" -> {
                Analytika.track(p, "daily.pass_zrusit", "zdroj", zd);
                open(p, "hlavni", null);
            }
            default -> {
                if (cil.startsWith("web/")) potvrzeniWebu(p, cil.substring(4), zd);
            }
        }
    }

    private void prikaz(Player p, String prikaz) {
        if (prikaz == null || prikaz.isBlank()) return;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), prikaz.replace("%player%", p.getName()));
    }

    /** Vyzvednutí dalšího dne (stejná pravidla i brána proti altům jako klik v chest menu), pak znovu dialog. */
    private void vyzvednout(Player p) {
        ClaimState s = plugin.rewards().evaluateFresh(p.getUniqueId());
        int den = s.nextDay();
        Reason r;
        AntiAlt.Context gate = null;
        try {
            if (den <= 0) r = s.reason();
            else {
                gate = AntiAltGate.context(p);
                r = plugin.rewards().claim(p.getUniqueId(), den, gate);
            }
        } catch (Database.DbException ex) {
            Log.severe("Vyzvednutí dne " + den + " pro " + p.getName() + " selhalo: " + ex.getMessage());
            Messages.sendMessage(p, "<#ff002e>Chyba databáze, zkus to prosím za chvíli.");
            return;
        }
        if (r == Reason.IP_LIMIT || r == Reason.PLAYTIME) {
            p.closeDialog();
            AntiAltGate.deny(p, r, gate);
            return;
        }
        if (r != Reason.OK) {
            Messages.sendTranslatedMessageTo(p, MenuListener.messageKey(r));
            RewardActions.playSound(p, "sound_denied");
            return;
        }
        Analytika.track(p, "daily.claim", "hodnota", den, "okno", "dialog", "zdroj", zdroje.getOrDefault(p.getUniqueId(), "prikaz"));
        RewardActions.deliver(p, den, null);
        open(p, "hlavni", null);
    }

    /** Všechny uplynulé dny Login Passu najednou; dnešní běžné vyzvednutí hráči zůstane. */
    private void vyzvednoutVse(Player p) {
        RewardService.BulkClaim v;
        AntiAlt.Context gate;
        try {
            gate = AntiAltGate.context(p);
            v = plugin.rewards().claimMissedVip(p.getUniqueId(), gate);
        } catch (Database.DbException ex) {
            Log.severe("Hromadné vyzvednutí pro " + p.getName() + " selhalo: " + ex.getMessage());
            Messages.sendMessage(p, "<#ff002e>Chyba databáze, zkus to prosím za chvíli.");
            return;
        }
        Reason r = v.reason();
        if (r == Reason.IP_LIMIT || r == Reason.PLAYTIME) {
            p.closeDialog();
            AntiAltGate.deny(p, r, gate);
            return;
        }
        if (r != Reason.OK) {
            Messages.sendTranslatedMessageTo(p, MenuListener.messageKey(r));
            RewardActions.playSound(p, "sound_denied");
            return;
        }
        Log.info("Hromadné vyzvednutí: " + p.getName() + ", dny Login Passu " + v.days());
        for (int den : v.days())
            Analytika.track(p, "daily.claim", "hodnota", den, "okno", "dialog-vse", "zdroj", zdroje.getOrDefault(p.getUniqueId(), "prikaz"));
        RewardActions.giveOrQueueMany(p.getUniqueId(), v.days(), "premium_claimed");
        open(p, "hlavni", null);
    }

    /** Tlačítko „Vyzvednout vše zpětně“, když hráči s Login Passem chybí aspoň dva uplynulé prémiové dny. */
    private void pridejVse(Stav st, List<ActionButton> tl) {
        int n = st.claim().missedVip().size();
        if (n < 2) return;
        tl.add(ActionButton.builder(zlate(t("tl.vse", "Vyzvednout vše zpětně")))
                .tooltip(mm(t("tl.vse-tip", "Vydá najednou všechny uplynulé<newline>prémiové dny (<#ffaa00>{n}</#ffaa00>). Připrav si<newline>volné místo v inventáři.")
                        .replace("{n}", String.valueOf(n))))
                .width(TLACITKO).action(nav("vse")).build());
    }

    // ------------------------------------------------------------ stav hráče

    private record Stav(Player hrac, ClaimState claim, ConfigManager cm, boolean login, boolean premium, boolean bonusDnes,
                        LocalDate loginDo, String premiumZbyva, Nabidka nabidka) {
        int dnes() {
            return claim.rewardDate().getDayOfMonth();
        }

        boolean vip(int den) {
            DailyRewardDay d = cm.getRewardForDay(den);
            return d != null && d.vip();
        }

        /** den na řadě (dny se vyzvedávají postupně, den N nejdřív N. v měsíci); po posledním dni dnešek */
        int naRade() {
            return claim.nextDay() > 0 ? claim.nextDay() : dnes();
        }

        /** vyzvednuto, dnes (jde vyzvednout teď), budouci, zamceno (den Login Passu bez passu); podle ClaimState */
        String stavDne(int den) {
            if (claim.claimedDays().contains(den)) return "vyzvednuto";
            if (vip(den) && !login) return "zamceno";
            if (den == claim.nextDay() && claim.canClaimNow()) return "dnes";
            return "budouci";
        }

        /**
         * Nejdřívější datum dne: den N nejdřív N. v měsíci a před ním běžné dny po jednom za den. Dny Login Passu
         * na běžné dny nečekají (s passem jdou vyzvednout hned, jakmile nastanou).
         */
        LocalDate nejdriv(int den) {
            LocalDate b = claim.rewardDate().withDayOfMonth(Math.min(den, claim.monthLength()));
            if (vip(den)) return b.isBefore(claim.rewardDate()) ? claim.rewardDate() : b;
            int prvni = claim.oldestDay();
            int k = claim.canClaimNow() && claim.nextDay() == prvni && !vip(prvni) ? 0 : 1;
            for (int d = Math.max(1, prvni); d < den; d++)
                if (!claim.claimedDays().contains(d) && !vip(d) && cm.getRewardForDay(d) != null) k++;
            LocalDate a = claim.rewardDate().plusDays(k);
            return a.isAfter(b) ? a : b;
        }
    }

    private Stav stav(Player p) {
        UUID u = p.getUniqueId();
        ClaimState c = plugin.rewards().evaluateFresh(u);
        boolean login = c.pass();
        LocalDate loginDo = null;
        if (login) {
            PassService.Info info = plugin.rewards().passInfo(u);
            if (info != null && info.lastDay() != null) loginDo = info.lastDay().plusDays(1);
        }
        boolean premium = p.hasPermission(cfg().getString("premium.pravo", "survival.login.tokeny"));
        String zbyva = premium ? papi(p, cfg().getString("premium.zbyva-placeholder", "%civiarank_premium_left%")) : "";
        return new Stav(p, c, plugin.configManager(), login, premium, premium && plugin.rewards().loginBonusToday(u),
                loginDo, zbyva, Nabidka.pro(login, premium));
    }

    /** PlaceholderAPI bez závislosti při kompilaci; bez něj nebo s nevyplněným placeholderem prázdný text. */
    private static String papi(Player p, String s) {
        if (s == null || s.isBlank() || Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) return "";
        try {
            String v = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(p, s);
            return v == null || v.equals(s) || v.contains("%") ? "" : v;
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    // ------------------------------------------------------------ hlavní obrazovka

    private Dialog hlavni(Stav st) {
        List<Component> radky = new ArrayList<>();
        radky.add(hlavicka(st));
        MonthVyloha v = st.cm().vyloha();
        if (!v.prazdna()) {
            radky.add(Component.space());
            // hover a klik na celé kartě: neviditelné úseky přes celou výšku banneru (klient bere hover jen po řádcích)
            Component pas = hoverKaret(st, v);
            radky.add(Component.text().append(banner(st, v)).append(pas).build());
            for (int i = 0; i < cfg().getInt("radku-pod-bannerem", 11); i++) radky.add(pas);
            radky.add(Component.space());
            radky.add(popiskyBanneru(st, v));
            radky.add(Component.space());
        } else radky.add(Component.space());
        cesty(st, radky);
        radky.add(Component.space());
        stavPassu(st, radky);

        List<ActionButton> tl = new ArrayList<>();
        boolean lze = st.claim().canClaimNow() && st.claim().nextDay() > 0;
        if (lze) {
            String text = t("tl.vyzvednout", "Vyzvednout den {den}").replace("{den}", String.valueOf(st.claim().nextDay()));
            tl.add(ActionButton.builder(zlate(text)).width(TLACITKO).action(nav("vyzvednout")).build());
        } else {
            tl.add(ActionButton.builder(mm(dalsiOdmena(st))).width(TLACITKO).build());
        }
        pridejVse(st, tl);
        tl.add(tlacitko(t("tl.mesic", "Celý měsíc"), nav("mesic")));
        tl.add(tlacitkoNabidky(st));
        tl.add(tlacitko(t("tl.zavrit", "Zavřít"), nav("zavrit")));
        return dialog(t("titulek.hlavni", "Denní odměny"), radky, tl, 2);
    }

    /** Neaktivní tlačítko bez odměny: kdy bude další. */
    private String dalsiOdmena(Stav st) {
        ClaimState c = st.claim();
        if (c.nextDay() <= 0) {
            LocalDate dalsiMesic = YearMonth.from(c.rewardDate()).plusMonths(1).atDay(1);
            return t("tl.konec", "Další odměna {datum}").replace("{datum}", dalsiMesic.getDayOfMonth() + ". " + dalsiMesic.getMonthValue() + ".");
        }
        Instant kdy = c.nextAvailableAt();
        long dny = kdy == null ? 1 : Math.max(1, Duration.between(plugin.time().now(), kdy).toHours() / 24 + 1);
        return dny <= 1 ? t("tl.zitra", "Další odměna zítra") : t("tl.za-dny", "Další odměna za {n} dny").replace("{n}", String.valueOf(dny));
    }

    private Component hlavicka(Stav st) {
        ClaimState c = st.claim();
        int zbyva = c.monthLength() - st.dnes();
        String s = t("hlavicka", "<!shadow><white>倊</white></!shadow> {mesic}" + TECKA + "vyzvednuto <#7ddc6a>{pocet}</#7ddc6a><#383838>/</#383838>{dnu}"
                        + TECKA + "do konce měsíce <#ffaa00>{zbyva}</#ffaa00>")
                .replace("{mesic}", MESICE[c.rewardDate().getMonthValue() - 1])
                .replace("{pocet}", String.valueOf(c.claimedCount())).replace("{dnu}", String.valueOf(c.monthLength()))
                .replace("{zbyva}", zbyva <= 0 ? t("dnes", "dnes") : com.fretka46.fDailyRewards.Core.CzFormat.days(zbyva));
        return mm(s);
    }

    /** Banner (dvě půlky po 224 px od středu) a přes něj zámky nebo fajfky podle hráče. Šířka řádku 0. */
    private Component banner(Stav st, MonthVyloha v) {
        String z = st.login() ? v.bannerPass() : v.banner();
        StringBuilder sb = new StringBuilder(mezera(-224)).append(z.charAt(0)).append(mezera(-1)).append(z.charAt(1)).append(mezera(-225));
        for (MonthVyloha.Polozka pol : v.polozky()) {
            boolean ma = !pol.dny().isEmpty() && pol.dny().stream().allMatch(d -> st.claim().claimedDays().contains(d));
            // s passem a nevyzvednutým dnem se nekreslí nic (ternár char/null by tu při rozbalení spadl na NPE)
            if (!ma && st.login()) continue;
            char ch = ma ? FAJFKA : ZAMEK;
            int x = pol.x() - 224 + 26;
            sb.append(mezera(x)).append(ch).append(mezera(-x - 15));
        }
        return art(sb.toString());
    }

    /** Řádek šířky 0: pro každou položku výlohy mezera přes její sloupec banneru s tooltipem a klikem na měsíc. */
    private Component hoverKaret(Stav st, MonthVyloha v) {
        List<MonthVyloha.Polozka> pol = new ArrayList<>(v.polozky());
        pol.sort(java.util.Comparator.comparingInt(MonthVyloha.Polozka::x));
        var r = Component.text().append(art(mezera(-224)));
        int od = 0;
        for (int i = 0; i < pol.size(); i++) {
            int doX = i + 1 < pol.size() ? (pol.get(i).x() + pol.get(i + 1).x()) / 2 : 448;
            if (doX > od) r.append(art(plocha(doX - od)).hoverEvent(tip(tipVylohy(st, pol.get(i)))).clickEvent(klikEvent("mesic")));
            od = Math.max(od, doX);
        }
        return r.append(art(mezera(224 - od))).build();
    }

    /** Neviditelná plocha šířky w pro hover (glyf U+E173 s posunem 9, zbytek mezerou). */
    private static String plocha(int w) {
        StringBuilder sb = new StringBuilder();
        int n = w / 9;
        for (int i = 0; i < n; i++) sb.append('\uE173');
        return sb.append(mezera(w - n * 9)).toString();
    }

    private Component popiskyBanneru(Stav st, MonthVyloha v) {
        var radek = Component.text();
        for (MonthVyloha.Polozka pol : v.polozky()) {
            String dny = pol.dny().size() == 1 ? t("vyloha.den", "den {den}").replace("{den}", String.valueOf(pol.dny().get(0)))
                    : t("vyloha.dilu", "{n} díly").replace("{n}", String.valueOf(pol.dny().size()));
            String text = pol.ikonka() + " <#ffaa00>" + pol.nazev() + "</#ffaa00>" + TECKA + dny;
            Component c = mm(text).hoverEvent(tip(tipVylohy(st, pol))).clickEvent(klikEvent("mesic"));
            int w = sirka(c);
            umisti(radek, pol.x() - 224 - w / 2, c, w);
        }
        return radek.build();
    }

    private List<Component> tipVylohy(Stav st, MonthVyloha.Polozka pol) {
        List<Component> tip = new ArrayList<>();
        tip.add(mm(pol.ikonka() + " <#ffaa00>" + pol.nazev() + "</#ffaa00>" + (pol.typ().isEmpty() ? "" : TECKA + pol.typ())));
        tip.add(Component.empty());
        for (String r : pol.popis()) for (String z : zalom(r)) tip.add(mm(z));
        if (!pol.popis().isEmpty()) tip.add(Component.empty());
        StringBuilder dny = new StringBuilder();
        for (int i = 0; i < pol.dny().size(); i++) {
            if (i > 0) dny.append(i == pol.dny().size() - 1 ? " a " : ", ");
            dny.append("<#ffaa00>").append(pol.dny().get(i)).append("</#ffaa00>");
        }
        boolean vip = pol.dny().stream().anyMatch(st::vip);
        tip.add(mm((pol.dny().size() == 1 ? "Den " : "Dny ") + dny + (vip ? TECKA + "<!shadow><white>㐈</white></!shadow> <#ffaa00>Login Pass</#ffaa00>" : "")));
        long mam = pol.dny().stream().filter(d -> st.claim().claimedDays().contains(d)).count();
        if (mam == pol.dny().size() && mam > 0) tip.add(mm(t("tip.mas", "<#7ddc6a>✔ Máš vyzvednuto</#7ddc6a>")));
        else if (vip && !st.login()) tip.add(mm(t("tip.jen-pass", "<!shadow><white>倓</white></!shadow> Jen s <!shadow><white>㐈</white></!shadow> <#ffaa00>Login Passem</#ffaa00>.")));
        else if (mam > 0) tip.add(mm(t("tip.dilu", "Vyzvednuto <#7ddc6a>{n}</#7ddc6a><#383838>/</#383838>{z}")
                .replace("{n}", String.valueOf(mam)).replace("{z}", String.valueOf(pol.dny().size()))));
        tip.add(Component.empty());
        tip.add(lista(t("lista.mesic", "Zobrazit celý měsíc")));
        return tip;
    }

    /** Čísla dní a dvě cesty (zdarma, Login Pass) v okně kolem dneška. Dlaždice 26 px, popisek drah vlevo 92 px. */
    private void cesty(Stav st, List<Component> radky) {
        int[] okno = Nabidka.okno(st.naRade(), st.claim().monthLength(), cfg().getInt("okno-dni", 11));
        int n = okno[1] - okno[0] + 1;
        int lab = 92, krok = 26;
        int vlevo = -(lab + n * krok) / 2;
        int x0 = vlevo + lab;

        var cisla = Component.text();
        for (int d = okno[0]; d <= okno[1]; d++) {
            Component c = mm((d == st.naRade() ? "<#ffaa00>" : "<#a8a8a8>") + d);
            int w = sirka(c);
            umisti(cisla, x0 + (d - okno[0]) * krok + 13 - w / 2, c, w);
        }
        radky.add(cisla.build());

        for (String draha : List.of("zdarma", "pass")) {
            boolean vipDraha = draha.equals("pass");
            var dlazdice = Component.text().append(art(mezera(x0)));
            for (int d = okno[0]; d <= okno[1]; d++) {
                boolean jeTu = st.cm().getRewardForDay(d) != null && st.vip(d) == vipDraha;
                String s = jeTu ? st.stavDne(d) : "prazdna";
                // posun pera = poslední neprůhledný sloupec + 2 (klient průhledné sloupce vpravo nepočítá):
                // dlaždice "dnes" má záři přes celých 26 px (posun 27), ostatní mají 2 px průhledný okraj (posun 25)
                Component c = art(String.valueOf(DEN.get(draha + "/" + s)) + mezera(s.equals("dnes") ? -1 : 1));
                if (jeTu) c = dlazdiceAkce(c, st, d, s);
                dlazdice.append(c);
            }
            dlazdice.append(art(mezera(-x0 - n * krok)));
            radky.add(dlazdice.build());
            Component popis = mm(vipDraha ? "<!shadow><white>㐈</white></!shadow> <#ffaa00>Login Pass</#ffaa00>"
                    : "<!shadow><white>倊</white></!shadow> Zdarma");
            var r2 = Component.text();
            umisti(r2, vlevo, popis, sirka(popis));
            radky.add(r2.build());
            radky.add(Component.space());
        }
    }

    /** Hover dne (odměny a stav) a klik: dnešní den vyzvedne, zamčený vede na Login Pass. */
    private Component dlazdiceAkce(Component c, Stav st, int den, String stav) {
        c = c.hoverEvent(tip(tipDne(st, den, stav)));
        if (stav.equals("dnes")) return c.clickEvent(klikEvent("vyzvednout"));
        if (stav.equals("zamceno")) return c.clickEvent(klikEvent("detail/login"));
        return c;
    }

    private List<Component> tipDne(Stav st, int den, String stav) {
        boolean vip = st.vip(den);
        List<Component> tip = new ArrayList<>();
        tip.add(mm((vip ? "<!shadow><white>㐈</white></!shadow>" : "<!shadow><white>倊</white></!shadow>") + " Den " + den
                + (vip ? TECKA + "<#ffaa00>Login Pass</#ffaa00>" : "")));
        tip.add(Component.empty());
        tip.add(mm(t("tip.odmeny", "Odměny:")));
        DailyRewardDay d = st.cm().getRewardForDay(den);
        if (d != null && d.item().lore() != null)
            for (String r : d.item().lore().split("\\r?\\n")) if (r.contains("·")) tip.add(mm(kostene(r)));
        tip.add(Component.empty());
        switch (stav) {
            case "vyzvednuto" -> tip.add(mm(t("tip.vyzvednuto", "<!shadow><white>倎</white></!shadow> <#7ddc6a>Vyzvednuto</#7ddc6a>")));
            case "zamceno" -> {
                tip.add(mm(t("tip.jen-pass", "<!shadow><white>倓</white></!shadow> Jen s <!shadow><white>㐈</white></!shadow> <#ffaa00>Login Passem</#ffaa00>.")));
                tip.add(Component.empty());
                tip.add(lista(t("lista.login", "Zobrazit Login Pass")));
            }
            case "dnes" -> tip.add(lista(t("lista.vyzvednout", "Vyzvednout odměnu")));
            default -> {
                LocalDate datum = st.nejdriv(den);
                tip.add(mm(t("tip.nejdriv", "<!shadow><white>候</white></!shadow> Nejdřív <#ffaa00>{datum}</#ffaa00>")
                        .replace("{datum}", datum.getDayOfMonth() + ". " + datum.getMonthValue() + ".")));
            }
        }
        return tip;
    }

    /**
     * Řádek seznamu odměn z lore: stříbrná zůstává jen tečce na začátku, názvy předmětů kostěně (style guide;
     * starší lore v MM_rewards.yml má názvy stříbrně).
     */
    static String kostene(String r) {
        int i = r.indexOf("·");
        if (i < 0) return r;
        return r.substring(0, i + 1) + r.substring(i + 1).replace("<#a8a8a8>", "<#F4EBDD>");
    }

    /** Dva rámečky vedle sebe: Login Pass a Premium Pass. Text je v rámečku od jeho levého okraje + 7 px. */
    private void stavPassu(Stav st, List<Component> radky) {
        int levy = -SIRKA_RAMECKU - 4, pravy = 4;
        int vipDnu = 0, vipMa = 0;
        for (int d = 1; d <= st.claim().monthLength(); d++)
            if (st.vip(d)) {
                vipDnu++;
                if (st.claim().claimedDays().contains(d)) vipMa++;
            }
        int denne = cfg().getInt("premium.denne", 10);

        String l1, l2, p1, p2;
        if (st.login()) {
            l1 = t("login.aktivni", "<!shadow><white>㐈</white></!shadow> <#ffaa00>Login Pass</#ffaa00>  <#7ddc6a>✔ aktivní</#7ddc6a>");
            l2 = t("login.aktivni-2", "do <#ffaa00>{do}</#ffaa00>" + TECKA + "prémiové dny <#7ddc6a>{ma}</#7ddc6a><#383838>/</#383838>{dnu}")
                    .replace("{do}", st.loginDo() == null ? "?" : st.loginDo().getDayOfMonth() + ". " + st.loginDo().getMonthValue() + ".");
        } else {
            l1 = t("login.neaktivni", "<!shadow><white>㐈</white></!shadow> <#ffaa00>Login Pass</#ffaa00>" + TECKA + "neaktivní");
            l2 = t("login.neaktivni-2", "odemkne <#ffaa00>{dnu}</#ffaa00> prémiových dní" + TECKA + MYS + " <#00bfff>Detail</#00bfff>");
        }
        l2 = l2.replace("{ma}", String.valueOf(vipMa)).replace("{dnu}", String.valueOf(vipDnu));
        if (st.premium()) {
            p1 = t("premium.aktivni", "<!shadow><white>丩</white></!shadow> <#00bfff>Premium Pass</#00bfff>  <#7ddc6a>✔ aktivní</#7ddc6a>");
            p2 = st.bonusDnes()
                    ? t("premium.aktivni-2", "dnes <!shadow><white>丩</white></!shadow> <#e6b0ff>{denne}</#e6b0ff> <#7ddc6a>✔</#7ddc6a>")
                    : t("premium.aktivni-2-ceka", "dnes <!shadow><white>丩</white></!shadow> <#e6b0ff>{denne}</#e6b0ff> po připojení");
            if (!st.premiumZbyva().isEmpty())
                p2 += t("premium.zbyva", TECKA + "zbývá <#ffaa00>{zbyva}</#ffaa00>").replace("{zbyva}", st.premiumZbyva());
        } else {
            p1 = t("premium.neaktivni", "<!shadow><white>丩</white></!shadow> <#00bfff>Premium Pass</#00bfff>" + TECKA + "neaktivní");
            p2 = t("premium.neaktivni-2", "<!shadow><white>丩</white></!shadow> <#e6b0ff>{denne}</#e6b0ff> každý den, až <!shadow><white>丩</white></!shadow> <#e6b0ff>{mesic}</#e6b0ff>"
                    + TECKA + MYS + " <#00bfff>Detail</#00bfff>");
        }
        p2 = p2.replace("{denne}", String.valueOf(denne)).replace("{mesic}", String.valueOf(denne * st.claim().monthLength()));

        HoverEvent<?> tipL = tip(tipPassu(st, true, vipDnu)), tipP = tip(tipPassu(st, false, vipDnu));
        ClickEvent kL = klikEvent("detail/login"), kP = klikEvent("detail/premium");
        var a = Component.text();
        a.append(art(mezera(levy) + (st.login() ? RAMECEK_LOGIN : RAMECEK_LOGIN_NE) + mezera(-SIRKA_RAMECKU - 1 - levy)
                + mezera(pravy) + (st.premium() ? RAMECEK_PREMIUM : RAMECEK_PREMIUM_NE) + mezera(-SIRKA_RAMECKU - 1 - pravy)));
        Component c;
        plochyRamecku(a, levy, pravy, tipL, tipP, kL, kP);
        c = mm(l1).hoverEvent(tipL).clickEvent(kL);
        umisti(a, levy + 7, c, sirka(c));
        c = mm(p1).hoverEvent(tipP).clickEvent(kP);
        umisti(a, pravy + 7, c, sirka(c));
        radky.add(a.build());
        var b = Component.text();
        plochyRamecku(b, levy, pravy, tipL, tipP, kL, kP);
        c = mm(l2).hoverEvent(tipL).clickEvent(kL);
        umisti(b, levy + 7, c, sirka(c));
        c = mm(p2).hoverEvent(tipP).clickEvent(kP);
        umisti(b, pravy + 7, c, sirka(c));
        radky.add(b.build());
        // rámeček (32 px) přesahuje druhý řádek textu o 9 px; i tenhle řádek nese hover rámečků
        var k = Component.text();
        plochyRamecku(k, levy, pravy, tipL, tipP, kL, kP);
        radky.add(k.build());
    }

    /** Neviditelné plochy přes celou šířku obou rámečků passů, aby hover a klik fungovaly všude v rámečku. */
    private void plochyRamecku(net.kyori.adventure.text.TextComponent.Builder r, int levy, int pravy,
                               HoverEvent<?> tipL, HoverEvent<?> tipP, ClickEvent kL, ClickEvent kP) {
        umisti(r, levy, art(plocha(SIRKA_RAMECKU)).hoverEvent(tipL).clickEvent(kL), SIRKA_RAMECKU);
        umisti(r, pravy, art(plocha(SIRKA_RAMECKU)).hoverEvent(tipP).clickEvent(kP), SIRKA_RAMECKU);
    }

    private List<Component> tipPassu(Stav st, boolean login, int vipDnu) {
        List<Component> tip = new ArrayList<>();
        if (login) {
            tip.add(mm("<!shadow><white>㐈</white></!shadow> <#ffaa00>Login Pass</#ffaa00>"));
            tip.add(Component.empty());
            for (String r : zalom(t("tip.login-popis", "Odemkne prémiové dny kalendáře. Tento měsíc jich je <#ffaa00>{dnu}</#ffaa00>.")
                    .replace("{dnu}", String.valueOf(vipDnu)))) tip.add(mm(r));
        } else {
            tip.add(mm("<!shadow><white>丩</white></!shadow> <#00bfff>Premium Pass</#00bfff>"));
            tip.add(Component.empty());
            for (String r : zalom(t("tip.premium-popis", "Za první připojení každý den dostaneš <!shadow><white>丩</white></!shadow> <#e6b0ff>{denne}</#e6b0ff>.")
                    .replace("{denne}", String.valueOf(cfg().getInt("premium.denne", 10))))) tip.add(mm(r));
        }
        tip.add(Component.empty());
        tip.add(lista(t("lista.detail", "Zobrazit ve VIP")));
        return tip;
    }

    /** Tlačítko na web podle passů hráče (Nabidka). Prodloužení otevře VIP dialog. */
    private ActionButton tlacitkoNabidky(Stav st) {
        Nabidka n = st.nabidka();
        if (n == Nabidka.PRODLOUZIT) return tlacitko(t("tl.prodlouzit", "Prodloužit passy"), nav("prodlouzit"));
        ConfigurationSection o = cfg().getConfigurationSection("obchod." + n.id());
        String text = t("tl.web", "{nazev} na webu").replace("{nazev}", o == null ? n.id() : o.getString("nazev", n.id()));
        if (mereniKoupe()) return tlacitko(text, nav("web/" + n.id()));
        return ActionButton.builder(mm(text)).width(TLACITKO).action(DialogAction.staticAction(ClickEvent.openUrl(url(n)))).build();
    }

    private boolean mereniKoupe() {
        return cfg().getBoolean("mereni-koupe", false);
    }

    private String url(Nabidka n) {
        String u = cfg().getString("obchod." + n.id() + ".url", "");
        return u == null || u.isBlank() ? cfg().getString("obchod-url", "https://thecivia.net/obchod") : u;
    }

    /** S mereni-koupe: klik zapíše daily.pass_klik a ukáže potvrzení s odkazem do obchodu. */
    private void potvrzeniWebu(Player p, String id, String zd) {
        Nabidka n;
        try {
            n = Nabidka.valueOf(id.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (n == Nabidka.PRODLOUZIT) return;
        Stav st = stav(p);
        Analytika.track(p, "daily.pass_klik", "predmet", n.id(), "zdroj", zd, "login", st.login(), "premium", st.premium());
        ConfigurationSection o = cfg().getConfigurationSection("obchod." + n.id());
        String nazev = o == null ? n.id() : o.getString("nazev", n.id());
        String cena = o == null ? "" : o.getString("cena", "");
        List<Component> radky = new ArrayList<>();
        radky.add(mm("<#ffaa00>" + nazev + "</#ffaa00>" + (cena.isEmpty() ? "" : TECKA + cena)));
        radky.add(Component.space());
        radky.add(mm(t("web.popis", "Odkaz otevře obchod na webu.")));
        List<ActionButton> tl = List.of(
                ActionButton.builder(mm(t("tl.otevrit-obchod", "Otevřít obchod"))).width(TLACITKO)
                        .action(DialogAction.staticAction(ClickEvent.openUrl(url(n)))).build(),
                tlacitko(t("tl.zpet", "Zpět"), nav("web/zrusit")));
        p.showDialog(dialog(t("titulek.web", "Obchod"), radky, tl, 2));
        RewardActions.playSound(p, "sound_menu");
    }

    // ------------------------------------------------------------ celý měsíc

    private Dialog mesic(Stav st) {
        List<Component> radky = new ArrayList<>();
        radky.add(hlavicka(st));
        radky.add(Component.space());
        int dnu = st.claim().monthLength();
        int krok = 13, lab = 16;
        int vlevo = -(lab + dnu * krok) / 2, x0 = vlevo + lab;

        var cisla = Component.text();
        for (int d : new int[]{1, 7, 14, 21, 28, dnu, st.naRade()}) {
            if (d > dnu || d != st.naRade() && Math.abs(d - st.naRade()) < 3) continue;
            Component c = mm((d == st.naRade() ? "<#ffaa00>" : "<#a8a8a8>") + d);
            int w = sirka(c);
            umisti(cisla, x0 + (d - 1) * krok + krok / 2 - w / 2, c, w);
        }
        int tx = x0 + (st.naRade() - 1) * krok + krok / 2 - 3;
        cisla.append(art(mezera(tx) + DNES + mezera(-tx - 8)));
        radky.add(cisla.build());
        // mini dlaždice (ascent 10) přesahují 3 px nad svůj řádek a uřízly by čísla
        radky.add(Component.space());

        for (String draha : List.of("zdarma", "pass", "aura")) {
            var r = Component.text();
            String ik = switch (draha) {
                case "zdarma" -> "<!shadow><white>倊</white></!shadow>";
                case "pass" -> "<!shadow><white>㐈</white></!shadow>";
                default -> "<!shadow><white>丩</white></!shadow>";
            };
            Component ikona = mm(ik).hoverEvent(tip(List.of(mm(switch (draha) {
                case "zdarma" -> ik + " Zdarma";
                case "pass" -> ik + " <#ffaa00>Login Pass</#ffaa00>";
                default -> ik + " <#00bfff>Premium Pass</#00bfff>";
            }))));
            umisti(r, vlevo, ikona, sirka(ikona));
            r.append(art(mezera(x0)));
            for (int d = 1; d <= dnu; d++) {
                String s;
                Component c;
                if (draha.equals("aura")) {
                    // historii bonusu plugin nezná: získaný ukazuje jen dnešek, minulé dny jsou neutrální
                    boolean ziskano = st.premium() && d == st.dnes() && st.bonusDnes();
                    s = ziskano ? "ziskano" : d < st.dnes() ? "prazdna" : st.premium() ? "budouci" : "nedostupne";
                    c = art(MINI.get("aura/" + s) + mezera(-1));
                } else {
                    boolean vipDraha = draha.equals("pass");
                    boolean jeTu = st.cm().getRewardForDay(d) != null && st.vip(d) == vipDraha;
                    s = jeTu ? st.stavDne(d) : "prazdna";
                    c = art(MINI.get(draha + "/" + s) + mezera(-1));
                    if (jeTu) c = dlazdiceAkce(c, st, d, s);
                }
                r.append(c);
            }
            r.append(art(mezera(-x0 - dnu * krok)));
            radky.add(r.build());
            radky.add(Component.space());
        }
        radky.add(Component.space());
        radky.add(mm(radekDnes(st)));
        int denne = cfg().getInt("premium.denne", 10);
        radky.add(mm((st.premium() ? t("mesic.premium-aktivni", "<!shadow><white>丩</white></!shadow> <#00bfff>Premium Pass</#00bfff>" + TECKA + "<#7ddc6a>aktivní</#7ddc6a>")
                : t("mesic.premium", "<!shadow><white>丩</white></!shadow> <#00bfff>Premium Pass</#00bfff> by ti dnes dal <!shadow><white>丩</white></!shadow> <#e6b0ff>{denne}</#e6b0ff>, za měsíc až <!shadow><white>丩</white></!shadow> <#e6b0ff>{mesic}</#e6b0ff>"))
                .replace("{denne}", String.valueOf(denne)).replace("{mesic}", String.valueOf(denne * dnu))).clickEvent(klikEvent("detail/premium")));

        List<ActionButton> tl = new ArrayList<>();
        if (st.claim().canClaimNow() && st.claim().nextDay() > 0)
            tl.add(ActionButton.builder(zlate(t("tl.vyzvednout", "Vyzvednout den {den}").replace("{den}", String.valueOf(st.claim().nextDay()))))
                    .width(TLACITKO).action(nav("vyzvednout")).build());
        else tl.add(ActionButton.builder(mm(dalsiOdmena(st))).width(TLACITKO).build());
        pridejVse(st, tl);
        tl.add(tlacitko(t("tl.zpet", "Zpět"), nav("hlavni")));
        return dialog(t("titulek.mesic", "Celý měsíc"), radky, tl, 2);
    }

    private String radekDnes(Stav st) {
        ClaimState c = st.claim();
        if (c.nextDay() <= 0) return t("mesic.vse", "<#7ddc6a>✔ Všechny odměny měsíce máš.</#7ddc6a>");
        if (c.canClaimNow()) return t("mesic.dnes", "<!shadow><white>倎</white></!shadow> Dnes můžeš vyzvednout <#ffaa00>Den {den}</#ffaa00>.")
                .replace("{den}", String.valueOf(c.nextDay()));
        return t("mesic.pozdeji", "<!shadow><white>候</white></!shadow> Den <#ffaa00>{den}</#ffaa00> půjde vyzvednout {kdy}.")
                .replace("{den}", String.valueOf(c.nextDay())).replace("{kdy}", dalsiOdmena(st).replace("Další odměna ", ""));
    }

    // ------------------------------------------------------------ stavebnice

    private Dialog dialog(String titulek, List<Component> radky, List<ActionButton> tl, int sloupce) {
        DialogBase base = DialogBase.builder(Component.text().append(cerna()).append(nadpis(titulek)).build())
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(List.of(zprava(radky)))
                .build();
        DialogType typ = DialogType.multiAction(tl).columns(Math.max(1, sloupce)).build();
        return Dialog.create(f -> f.empty().base(base).type(typ));
    }

    /**
     * Text těla bez bílého rámečku, který klient kreslí kolem zaměřeného textu: hrany překryjí proužky
     * v pozadí (stejně jako VIP dialog CiviaRanku).
     */
    private DialogBody zprava(List<Component> radky) {
        int n = radky.size() + 2;
        int vyska = n * 9 + 8;
        int pul = SIRKA_TELA / 2 + 4;
        StringBuilder a = new StringBuilder();
        int x = 0;
        for (int strana : new int[]{-pul - 2, pul - 2}) {
            a.append(mezera(strana - x));
            for (int d = 0; d * 72 < vyska + 4 && d < 12; d++) a.append((char) (0xE420 + d)).append(mezera(-5));
            x = strana;
        }
        a.append(mezera(-pul - x));
        a.append('').append(mezera(-1)).append('').append(mezera(pul - 481));
        String b = mezera(-pul) + "" + mezera(-1) + "" + mezera(pul - 481);
        List<Component> out = new ArrayList<>();
        out.add(pozadi(a.toString()));
        out.addAll(radky);
        out.add(pozadi(b));
        return DialogBody.plainMessage(spoj(out), SIRKA_TELA);
    }

    private Component pozadi(String znaky) {
        return Component.text(znaky).font(Key.key(fontPozadi())).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
    }

    private Component art(String znaky) {
        return Component.text(znaky).font(Key.key(font())).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
    }

    /** Pozadí přes celou obrazovku (16 sloupců po 10 čtvercích 256 px v titulku), kreslí ho shader. */
    private Component cerna() {
        StringBuilder sb = new StringBuilder(mezera(-2048));
        for (int sl = 0; sl < 16; sl++) {
            for (int r = 0; r < 10; r++) {
                sb.append((char) ('' + r)).append(mezera(-1));
                if (r < 9) sb.append(mezera(-256));
            }
        }
        return pozadi(sb.append(mezera(-2048)).toString());
    }

    /** Nadpis ve dvojnásobné velikosti se zlatou linkou pod ním (jako VIP v2). */
    private Component nadpis(String titulek) {
        String fn = cfg().getString("font-nadpisu", "thecivia:vip_nadpis_zlaty");
        if (fn == null || fn.isBlank()) return mm(titulek);
        Component text = mm(titulek).font(Key.key(fn));
        String plain = PlainTextComponentSerializer.plainText().serialize(text);
        int w = plain.codePoints().map(cp -> cp == ' ' ? 8 : 2 * SIRKY.getOrDefault(cp, 6) - 1).sum();
        String linka = mezera(-(w / 2) - 80) + "" + mezera(-161 + 80 + w / 2);
        // klient dává vpravo od titulku tlačítko varování, titulek je o 11 px vlevo od středu
        return Component.text().append(art(mezera(22))).append(text).append(pozadi(linka)).build();
    }

    /** Zlaté tlačítko: glyf pozadí a text na středu, popisek má přesně šířku glyfu (klient ho neroluje). */
    private Component zlate(String text) {
        Component c = mm(text);
        int tw = sirka(c);
        int l = Math.max(0, (SIRKA_ZLATEHO - tw) / 2);
        return Component.text()
                .append(art(TLACITKO_ZLATE + mezera(-SIRKA_ZLATEHO - 1) + mezera(l)))
                .append(c)
                .append(art(mezera(SIRKA_ZLATEHO - l - tw)))
                .build();
    }

    private static ActionButton tlacitko(String text, DialogAction a) {
        return ActionButton.builder(mm(text)).width(TLACITKO).action(a).build();
    }

    private static DialogAction nav(String cil) {
        return DialogAction.customClick(Key.key(NS, PREFIX + cil), null);
    }

    private static ClickEvent klikEvent(String cil) {
        return ClickEvent.custom(Key.key(NS, PREFIX + cil));
    }

    /** Prvek na pozici x od středu řádku a zpět na střed (řádek tak drží změřenou šířku 0). */
    private void umisti(net.kyori.adventure.text.TextComponent.Builder radek, int x, Component c, int w) {
        radek.append(art(mezera(x))).append(c).append(art(mezera(-x - w)));
    }

    private static Component lista(String akce) {
        return mm(MYS + " <#a8a8a8>·</#a8a8a8> <#00bfff>" + akce + "</#00bfff>");
    }

    /** Tooltip v rámečku packu (dialog.tooltip-styl, výchozí thecivia/special): mezera vpravo, prázdný řádek dole. */
    private HoverEvent<?> tip(List<Component> radky) {
        List<Component> r = new ArrayList<>();
        for (Component k : radky) r.add(Component.text().append(k).append(Component.space()).build());
        r.add(Component.empty());
        ItemStack nosic = ItemStack.of(Material.PAPER);
        nosic.setData(DataComponentTypes.CUSTOM_NAME, r.get(0));
        nosic.setData(DataComponentTypes.LORE, ItemLore.lore(r.subList(1, r.size())));
        Key k = com.fretka46.fDailyRewards.Utils.MenuHover.STYL;
        try {
            k = Key.key(cfg().getString("tooltip-styl", "minecraft:thecivia/special"));
        } catch (InvalidKeyException ignored) {
            // neplatný klíč v configu, zůstane rámeček menu
        }
        nosic.setData(DataComponentTypes.TOOLTIP_STYLE, k);
        return nosic.asHoverEvent();
    }

    /** Zalomení po slovech na šířku tooltipu (38 znaků). */
    static List<String> zalom(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isBlank()) return out;
        String radek = "";
        for (String slovo : s.split(" ")) {
            String zkus = radek.isEmpty() ? slovo : radek + " " + slovo;
            if (!radek.isEmpty() && sirka(mm(zkus)) > SIRKA_TIPU) {
                out.add(radek);
                radek = slovo;
            } else radek = zkus;
        }
        if (!radek.isEmpty()) out.add(radek);
        return out;
    }

    /** Mezera z pevné sady ±2^k (U+E800 záporné, U+E820 kladné, k = 0..9). */
    static String mezera(int px) {
        if (px == 0) return "";
        int base = px < 0 ? 0xE800 : 0xE820;
        int v = Math.abs(px);
        StringBuilder sb = new StringBuilder();
        for (int k = 9; k >= 0; k--) {
            int d = 1 << k;
            while (v >= d) {
                sb.append((char) (base + k));
                v -= d;
            }
        }
        return sb.toString();
    }

    /** Šířka textu ve výchozím fontu s packem (posun pera, tabulka sirky.properties z vip_sirky_gen.py). */
    static int sirka(Component c) {
        String s = PlainTextComponentSerializer.plainText().serialize(c);
        return s.codePoints().map(cp -> SIRKY.getOrDefault(cp, 6)).sum();
    }

    private static Map<Integer, Integer> nactiSirky() {
        Map<Integer, Integer> m = new HashMap<>();
        Properties p = new Properties();
        try (InputStream in = DailyDialog.class.getResourceAsStream("/sirky.properties")) {
            if (in != null) p.load(in);
        } catch (IOException ignored) {
            // bez tabulky 6 px na znak
        }
        p.forEach((k, v) -> m.put(Integer.parseInt(k.toString(), 16), (int) Math.round(Double.parseDouble(v.toString()))));
        return m;
    }

    static Component mm(String s) {
        return MM.deserialize(s).colorIfAbsent(KOSTENA).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static Component spoj(List<Component> radky) {
        var b = Component.text();
        for (int i = 0; i < radky.size(); i++) {
            if (i > 0) b.append(Component.newline());
            b.append(radky.get(i));
        }
        return b.build();
    }
}
