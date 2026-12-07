# Spring Control – Android aplikace pro Dacii Spring

Nativní Android aplikace (**Kotlin + Jetpack Compose + Jetpack Glance**) jako rychlá, přehledná a spolehlivá náhrada oficiální aplikace *My Dacia*, optimalizovaná pro **Dacia Spring 2024–2025 (`XBG2VE`)**.

## Hlavní funkce
- **Více účtů a více vozů:** přihlášení více různých účtů My Dacia i správa více vozů pod jedním účtem, vlastní pojmenování vozů (např. *„Spring doma“*, *„Spring práce“*), rychlé přepínání přímo na hlavní obrazovce.
- **Okamžitý start (cache-first):** okamžité vykreslení posledního stavu z lokální Room databáze a tichá paralelní obnova na pozadí.
- **Přehled vozu:** % nabití (SoC), odhadovaný dojezd (km), stav kabelu a nabíjení (výkon v kW, zbývající čas, teplota baterie), najeté kilometry (cockpit), GPS poloha s otevřením v Mapách a stav klimatizace.
- **Ovládání optimalizované pro `XBG2VE` (Spring 2024–2025):**
  - **Limit nabíjení (`soc-levels`):** rychlá tlačítka `80 %` / `90 %` / `100 %` + posuvník `55 %–100 %` přímo na hlavní obrazovce.
  - **Spuštění nabíjení:** přes KCM endpoint `kcm/v1/vehicles/{vin}/ev/settings` (u staršího `XBG1VE` automaticky `charge/pause-resume`).
  - **Předehřev / klimatizace (HVAC):** volba cílové teploty, spuštění i spolehlivé zastavení (`"action": "stop"` pro `XBG2VE`).
  - **Vyhledání vozu:** bliknutí světly a zatroubení (`actions/horn-lights`).
- **Android widget na plochu (Jetpack Glance):** výběr konkrétního vozu pro každou instanci widgetu, ukazatel SoC, dojezdu, nabíjení, času aktualizace a tlačítko pro okamžitou obnovu + volitelná periodická obnova přes WorkManager.
- **Bezpečnost a přímá komunikace:** bez jakéhokoli cizího meziserveru – přímá komunikace na Gigya & Kamereon včetně podpory **2FA ověření kódem z e-mailu** a uložení `login_token` + `gmid`/`ucid` šifrovaně přes **Android Keystore (AES-256-GCM)**. Heslo se nikdy neukládá na disk.
- **Udržovatelnost:** možnost ručně změnit **Kamereon API klíč** i region/locale (výchozí `cs_CZ`) přímo v Nastavení a vestavěný **diagnostický log** s automatickou redakcí citlivých údajů a kopírováním do schránky.

## Sestavení APK

### Automaticky přes GitHub Actions
Workflow [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) při každém pushi spustí unit testy a sestaví instalovatelný balíček `SpringControl-debug-apk` dostupný ke stažení v záložce **Actions → Artifacts**.

### Lokálně
```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```
Výsledné APK najdete v `app/build/outputs/apk/debug/app-debug.apk`.
