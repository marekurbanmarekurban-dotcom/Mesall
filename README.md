# MESAL – všechny zprávy od jednoho člověka na jednom místě

Android aplikace, která spojí kontakty a zprávy z Gmailu, WhatsAppu, Messengeru a Instagramu
pod jednu osobu. Všechna data zůstávají jen v telefonu (lokální databáze).

## Jak se do aplikace dostanou zprávy

| Zdroj | Jak | Co umí |
|---|---|---|
| Kontakty | oprávnění ke kontaktům v telefonu | vytvoří osoby i s e-maily a čísly |
| Gmail | oficiální Gmail API, jen čtení | e-maily za 90 dní i s přílohami, doručené i odeslané |
| Outlook / Hotmail | Microsoft Graph (Mail.Read), jen čtení | e-maily za 90 dní i s přílohami |
| Seznam e-mail | IMAP (imap.seznam.cz) | e-maily za 90 dní i s přílohami (doručené + odeslané) |
| WhatsApp, Messenger, Instagram – nové zprávy | čtení notifikací (Android) | příchozí zprávy od chvíle zapnutí |
| WhatsApp – historie | export chatu „S médii“ (.zip) | celá historie jednoho chatu i s fotkami a videi |
| Messenger, Instagram – historie | „Stáhnout vaše informace“ v JSON, vybrat rozbalenou složku | celá historie i s fotkami (bez end‑to‑end šifrovaných chatů, pokud je Meta do exportu nedá) |

Přílohy do 5 MB se ukládají do telefonu, větší jsou vidět jen jako název („jen v původní schránce“).
Z notifikací se ukládá náhled fotky, pokud ho aplikace do notifikace dá (typicky WhatsApp).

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

### Nastavení Outlooku (jednorázově, ~5 minut)

1. [portal.azure.com](https://portal.azure.com/) → **App registrations** → **New registration**
   (přihlásit se jde i osobním účtem Microsoft / Hotmail).
2. Supported account types: **Accounts in any organizational directory and personal Microsoft accounts**.
3. Redirect URI: platforma **Public client/native (mobile & desktop)**, hodnota `cz.mesal.app://auth`.
4. Po vytvoření zkopírujte **Application (client) ID** a vložte ho v aplikaci do Zdroje → Outlook.
5. *API permissions*: mělo by tam být `User.Read`; přidejte **Microsoft Graph → Delegated → Mail.Read**.

### Seznam e-mail

Stačí e-mail a heslo. Pokud máte zapnuté dvoufázové ověření, vytvořte si v nastavení účtu Seznam
**heslo pro aplikace** a použijte to. Heslo se v telefonu ukládá šifrovaně (Android Keystore).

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
