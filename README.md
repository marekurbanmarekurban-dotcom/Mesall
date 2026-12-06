# MESAL – všechny zprávy od jednoho člověka na jednom místě

Android aplikace, která spojí kontakty a zprávy z Gmailu, WhatsAppu, Messengeru a Instagramu
pod jednu osobu. Všechna data zůstávají jen v telefonu (lokální databáze).

## Jak se do aplikace dostanou zprávy

| Zdroj | Jak | Co umí |
|---|---|---|
| Kontakty | oprávnění ke kontaktům v telefonu | vytvoří osoby i s e-maily a čísly |
| Gmail | oficiální Gmail API, jen čtení | předmět + úryvek e-mailů za 90 dní, doručené i odeslané |
| WhatsApp, Messenger, Instagram – nové zprávy | čtení notifikací (Android) | příchozí zprávy od chvíle zapnutí |
| WhatsApp – historie | export chatu (.txt / .zip) | celá historie jednoho chatu |
| Messenger, Instagram – historie | „Stáhnout vaše informace“ v JSON | celá historie (bez end‑to‑end šifrovaných chatů, pokud je Meta do exportu nedá) |

Meta nemá oficiální API pro čtení soukromých zpráv osobních účtů, proto aplikace nepoužívá
neoficiální „bridge“, které porušují podmínky Mety a hrozí za ně zablokování účtu.

## Párování na osoby

1. E-mail nebo telefon ze zprávy = e-mail / telefon v kontaktech → přiřadí se automaticky.
2. Jméno ve WhatsAppu / Messengeru / Instagramu = jméno kontaktu → přiřadí se automaticky.
3. Ostatní se objeví v záložce **Nepřiřazené**, kde jedním klepnutím vyberete osobu nebo vytvoříte novou.
4. V detailu osoby → **Účty** můžete účet odebrat nebo osobu sloučit s jinou.

## Spuštění

1. Nainstalujte [Android Studio](https://developer.android.com/studio), otevřete tuto složku a nechte doběhnout Gradle.
2. Připojte telefon (USB ladění) a klikněte na ▶ Run.
3. Nebo bez Android Studia: každá změna v `main` se automaticky sestaví a nejnovější `MESAL.apk` je v [Releases](../../releases/latest).

### Nastavení Gmailu (jednorázově, ~5 minut)

Google vyžaduje, aby aplikace měla svého OAuth klienta:

1. [Google Cloud Console](https://console.cloud.google.com/) → nový projekt.
2. *APIs & Services → Library* → zapněte **Gmail API**.
3. *OAuth consent screen* → typ **External**, stav **Testing**, do *Test users* přidejte svůj Gmail.
   Přidejte scope `https://www.googleapis.com/auth/gmail.readonly`.
4. *Credentials → Create credentials → OAuth client ID → Android*:
   - package name: `cz.mesal.app`
   - SHA‑1: `D5:91:36:09:08:5C:35:4E:6D:F3:F7:6C:02:9A:63:1F:3B:AD:18:DF` (pevný klíč `app/debug.keystore`, platí i pro APK z Releases)
5. Hotovo, v aplikaci v záložce **Zdroje** klepněte na **Připojit Gmail**.

V režimu *Testing* aplikace funguje pro vás (a až 100 testovacích uživatelů) bez schvalování od Googlu.
Kdyby se aplikace měla vydat veřejně, scope `gmail.readonly` vyžaduje bezpečnostní audit Googlu.

### Notifikace

Zdroje → **Povolit přístup k notifikacím** → zapnout MESAL. Zachytí se jen zprávy, které se ukážou
jako notifikace (ztlumené chaty ne). Vlastní odeslané zprávy z notifikací nejdou, ty doplní export.

## Struktura

- `data/` – databáze Room: `Person` (osoba), `Identity` (účet v jednom kanálu), `Message`
- `ingest/` – zdroje: kontakty, Gmail, notifikace, importy exportů
- `ui/` – obrazovky v Jetpack Compose

## Další kroky (nápady)

- Celé tělo e-mailu a automatická synchronizace Gmailu na pozadí (WorkManager)
- Odpovídání: e-mail přes Gmail API, chaty otevřením konverzace v původní aplikaci
- Telegram / Signal / SMS
