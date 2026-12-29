# Spring Control – Android aplikace pro Dacii Spring

> [!IMPORTANT]
> ## ⬇️ Kde stáhnout aplikaci (APK pro Android)
>
> ### 👉 [**STÁHNOUT NEJNOVĚJŠÍ VERZI (GitHub Releases)**](https://github.com/martinxsin/dacia-spring-app/releases/latest)
>
> 1. Klepněte na odkaz výše (**Nejnovější verze**).
> 2. V sekci **Assets** klepněte přímo na soubor **`SpringControl-vX.Y.Z.apk`** (není potřeba rozbalovat žádný ZIP).
> 3. Soubor otevřete v telefonu a zvolte **Instalovat / Aktualizovat** – všechny přihlášené účty, tokeny i nastavení zůstanou zachované.
>
> [📋 Přehled všech vydaných verzí (Releases)](https://github.com/martinxsin/dacia-spring-app/releases)

---

Nativní Android aplikace (**Kotlin + Jetpack Compose + Jetpack Glance**) jako rychlá, přehledná a spolehlivá náhrada oficiální aplikace *My Dacia*, optimalizovaná přímo pro **Dacia Spring 2024–2025 (`XBG2VE`)**.

## Hlavní funkce
- **Více účtů a více vozů:** přihlášení více různých účtů My Dacia i správa více vozů pod jedním účtem, vlastní pojmenování vozů (např. *„Spring doma“*, *„Spring práce“*), rychlé přepínání přímo na hlavní obrazovce.
- **Okamžitý start (cache-first) a ochrana účtu před omezením:** okamžité vykreslení posledního stavu z lokální Room databáze, volitelný interval automatické obnovy (`Jen ručně / 5 / 10 / 30 min`) a automatická pauza při rate-limitu serveru Dacia.
- **Přehled vozu:** % nabití (SoC), odhadovaný dojezd (km), stav kabelu a nabíjení (výkon v kW, zbývající čas, teplota baterie), najeté kilometry (cockpit), GPS poloha s otevřením v Mapách a stav klimatizace.
- **Ovládání optimalizované pro `XBG2VE` (Spring 2024–2025):**
  - **Limit nabíjení (`soc-levels`):** rychlá tlačítka `80 %` / `90 %` / `100 %` + posuvník `55 %–100 %` přímo na hlavní obrazovce.
  - **Plánování nabíjení (`ev/settings`):** více časových programů, rychlé profily na 1 klepnutí a **chytrý výpočet okna odkdy → dokdy podle cílového času nabití** (výchozí **Wallbox 16 A · 3,7 kW** + rezerva **+40 min**).
  - **Spuštění nabíjení:** přes KCM endpoint `kcm/v1/vehicles/{vin}/ev/settings` (u staršího `XBG1VE` automaticky `charge/pause-resume`).
  - **Předehřev / klimatizace (HVAC):** spuštění i spolehlivé zastavení (`"action": "stop"` pro `XBG2VE`).
  - **Vyhledání vozu:** bliknutí světly a zatroubení (`actions/horn-lights`).
- **Kalkulačka Spring (26,8 kWh) a lokální grafy:** 0 požadavků na server navíc — odhad doby nabití (výchozí Wallbox 16 A) a grafy vývoje přepočteného 100% dojezdu i nabití baterie z lokální cache.
- **Android widget na plochu (Jetpack Glance):** výběr konkrétního vozu pro každou instanci widgetu, ukazatel SoC, dojezdu, nabíjení a úsporná 1-požadavková obnova přes WorkManager.
- **Kontrola aktualizací přímo v aplikaci:** v sekci **Nastavení → Aktualizace aplikace (GitHub)** lze zkontrolovat novou verzi přímo proti GitHub Releases a jedním klepnutím otevřít stránku ke stažení (pro soukromý repozitář lze volitelně zadat šifrovaně uložený čtecí GitHub token).
- **Bezpečnost a přímá komunikace:** bez jakéhokoli cizího meziserveru – přímá komunikace na Gigya & Kamereon včetně podpory **2FA ověření kódem z e-mailu** a uložení tokenů šifrovaně přes **Android Keystore (AES-256-GCM)**. Heslo se nikdy neukládá na disk.

## Sestavení APK

### Automaticky přes GitHub Actions
Workflow [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) při každém pushi na `main` spustí unit testy, sestaví podepsané APK a automaticky jej vydá v [**GitHub Releases**](https://github.com/martinxsin/dacia-spring-app/releases/latest) jako `SpringControl-vX.Y.Z.apk`.

### Lokálně
```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```
Výsledné APK najdete v `app/build/outputs/apk/debug/app-debug.apk`.
