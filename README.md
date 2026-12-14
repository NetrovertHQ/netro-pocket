# Netro Pocket

**your wallet's trades, live in your pocket**

connect your Solana wallet and see your real PnL, bags and best trades, priced live by CoinGecko.

Netro Pocket is a native Android app (Kotlin and Jetpack Compose) from the team behind [Netro Signal](https://t.me/netrosignal_bot). Built in December 2026 for the **Superteam x CoinGecko Long Tail hackathon (Seeker track)**.

- **Built from Solana Mobile's kotlin-compose-minimal template (`npx solana-mobile create`).** The Android project in `app/` starts from the unmodified template commit `6a270d2` ("chore: initial commit", made by `npx solana-mobile@0.6.0 create netro-pocket-tpl --template kotlin-compose-minimal` on Dec 7, 2026), merged into this repo in commit `3dbe7e6`. The CLI output is in [`docs/template-create-output.txt`](docs/template-create-output.txt). The wallet connection is the template's Seeker Connect setup.
- **Built for Long Tail, after the Dec 1, 2026 start:** every commit in this repo is dated Dec 7, 2026 (`git log --reverse`).

## What it does
- **Sign in with your Solana wallet** through Seeker Connect, as wired by the template: the Seeker Wallet on a Seeker, or any Mobile Wallet Adapter wallet (Phantom, Solflare) on other Android phones. You connect, then sign a one-time sign-in message from our server. The only thing you sign is a sign-in message: free, moves no funds, no transactions.
- **Wallet tab (main)**: your real on-chain Solana trading over the last 30 days (up to your last 300 transactions):
  - total, realized and unrealized PnL (average-cost method)
  - win rate on closed tokens
  - a 7-day or 30-day realized PnL chart
  - open bags priced live by CoinGecko
  - best and worst trade, and your recent swaps
  - **1.4.0:** tap a bag for a light price chart (30s, 1m, 5m or 15m, one line, from CoinGecko onchain OHLCV) and its top traders
  - **1.4.0:** tokenized stocks and real-world assets you hold (from CoinGecko wallet balances) in the same rows, with a small **Stock** or **RWA** tag
  - **1.4.0:** a weekly snapshot card: realized profit from your sells in the last 7 days divided by what those tokens cost you (average cost). It can be hidden for the week or shared as an image.
  - **1.4.0:** tap your best or worst trade to share it as a card with the Netro Pocket mark
- **Practice tab (optional)**: link your Netro Signal Telegram account with a one-time code (`/pocket` in the bot) to see your practice record (fake money): win rate, the alert types that work for you, and practice bags. Dead practice bags can be written off from the app through the bot's own `/writeoff`. Real wallet bags never get a write-off button, because Pocket can't and won't touch real positions.
  - **1.4.0:** tap a practice bag to sell 25%, 50% or all, or set an optional take-profit (+50/+100/+200%) or stop-loss (−20/−30/−50%). These run the bot's own practice sell and TP/SL code, with every price and fill check it uses in Telegram.
  - **1.4.0: Copy this trade (practice only)** from one of your own buys, a practice bag or a top trader's buy. The amount is pre-filled and editable, then the bot's token check is shown before you confirm a fake buy. Your real wallet is never touched.
- **Market**: BTC, SOL, ETH and BNB prices plus the total crypto market cap, from CoinGecko, and **Your tokens**: paste up to 10 Solana token addresses to watch their price and 24h change. **1.4.0:** tap a token for the chart, its top traders by realized profit (CoinGecko, beta; likely bots with over 10,000 trades are marked) and each trader's recent buys, plus an optional **dev watch** that sends a Telegram alert from Netro Signal if the token's dev sells (linked accounts).
- **Big-move nudges**: local notifications when an open bag or a watched token moves 15, 25 or 50 points. **1.4.0:** bags and watched tokens past that threshold show a one-line "why it moved" from market data (not news).
- **Light and dark mode**: follows your phone by default. A labeled **☀️ Light** / **🌙 Dark** pill sits on every main screen's top bar (never a bare icon), and Settings has a System / Light / Dark choice.

Pocket is read-only for your wallet. It never holds keys, never signs transactions and never trades with real funds. Practice actions use fake money and run inside the Netro Signal bot.

## How CoinGecko API is used
All CoinGecko calls run on our server (`server/pocketapi.py`, `server/walletpnl.py`, `server/pocketx.py`). The app never calls CoinGecko directly, and the key stays on the server.

| Endpoint | What it powers |
|---|---|
| `/onchain/simple/networks/solana/token_price/{addresses}` | USD price and 24h change for open bags, wallet swaps and the "Your tokens" watchlist |
| `/onchain/networks/solana/tokens/multi/{addresses}` | Token symbol, name and logo for bags, swaps, practice bags and the watchlist (logos since 1.4.2) |
| `/coins/solana/market_chart` | SOL price history, used to price swaps made in SOL |
| `/onchain/wallets/{wallet}/balances` | Your tokenized stocks and real-world assets |
| `/coins/markets` (by category) | The Stock or RWA tag on those holdings |
| `/onchain/networks/solana/tokens/{token}/ohlcv/{timeframe}` | The candle chart on a bag or token (30s, 1m, 5m or 15m) |
| `/onchain/networks/solana/tokens/{token}/top_traders` | Top traders on a token, by realized profit |
| `/onchain/networks/solana/wallets/{wallet}/trades` | A top trader's recent buys |
| `/simple/price` | BTC, SOL, ETH and BNB prices on the Market tab |
| `/global` | Total crypto market cap on the Market tab |
| "Why it moved" (via the Netro Signal bot's `cgmove`) | `/global`, `/simple/price`, `/coins/top_gainers_losers`, `/onchain/networks/solana/trending_pools`, `/onchain/categories` and `/onchain/networks/solana/pools/{pool}/ohlcv/day` |

Your wallet's swaps themselves are read from Solana by our server, then priced with CoinGecko to work out PnL, win rate and best and worst trades. Every data screen shows a CoinGecko credit ("Prices by CoinGecko", "Data by CoinGecko" or "Live prices by CoinGecko") with the CoinGecko mark.

## Data attribution
Prices and market data come from the **[CoinGecko API](https://www.coingecko.com/en/api?utm_source=netropocket&utm_medium=referral)**. Every data screen in the app shows "by CoinGecko" with the CoinGecko mark. The CoinGecko key lives only on our server and is never shipped in the APK.

## Install (judges)
1. Download the always-latest `NetroPocket.apk` from the [latest release](../../releases/latest), or tap **Download for Android** on [pocket.netroverthq.com](https://pocket.netroverthq.com).
2. On your Seeker or any Android 8+ phone, open the file and allow installs from this source.
3. You need a Solana wallet app with Mobile Wallet Adapter (Seeker's built-in wallet, Phantom or Solflare).
4. Open Netro Pocket, tap the Seeker Connect button, approve the connection in your wallet, then approve the sign-in message. Your wallet tab fills in within a few seconds. Linking Netro Signal (Practice tab) is optional.

## How it fits together
```
Android app (Kotlin, Jetpack Compose, Seeker Connect / MWA; from the kotlin-compose-minimal template)
   │  HTTPS
   ▼
pocketapi.py  (own service: wallet sign-in, CoinGecko proxy, link codes)
   ├─ walletpnl.py: reads the wallet's swaps over our server-side Solana RPC, cached and capped, priced with CoinGecko
   │  signed request files (HMAC, 60 s expiry)
   ▼
pocketq.py inside the Netro Signal bot process → practice.writeoff / sell / TP-SL / buy preview and confirm, devwatch
              (same lock and rules as the Telegram commands)
```
- `app/`: the Android app (minSdk 26, targetSdk 35, `mobile-wallet-adapter-clientlib-ktx` 2.0.7).
- `server/pocketapi.py`: the API, which runs behind nginx HTTPS at `/pocket/api/`.
- `server/pocketx.py`: 1.4.0 read endpoints: chart, top traders, trader trades, holdings with Stock/RWA tags, why it moved (cached).
- `server/walletpnl.py`: on-chain swap reader and PnL engine. The RPC endpoint comes from a server env var and is never in the app or this repo. Parsed transactions are cached on disk, and history is capped at 300 txs or 30 days, with a daily credit cap.
- `server/pocketlink.py`: signed, short-lived link codes, shared by the bot and the API.
- `server/pocketq.py`: the request queue the bot runs, so practice writes never race live trades.
- `server/pocketauth.py`: sign-in message check, sessions and rate limits (see Security).
- `site/`: the static landing page and link-preview image served at https://pocket.netroverthq.com (nginx, separate from the API).
- `tests/`: end-to-end and offline tests.

## Security (1.2.0)
- Sign-in message is bound to the domain, app, chain, nonce, issued-at and expiry, verified server-side, with replay protection. Link codes are one-time.
- The app talks to the API with OkHttp: typed errors (dns, tls, timeout), silent retries for reads, never replays a POST, real certificate checks. If a phone's DNS is stale or filtered, it falls back to the server's fixed address while still validating the certificate for the real hostname.
- Sessions are random server-side tokens: 7 days, refreshed with rotation, 30 days at most from the signature, revoked on sign out and unlink.
- The app stores the session in Android Keystore-encrypted storage, allows HTTPS only, and disables backups.
- API host is `pocket.netroverthq.com`, with `96-30-198-115.sslip.io` as a fallback. Rate limits per IP and per wallet on every endpoint, stricter on sign-in, link and write-off.
- The service runs sandboxed under systemd. Practice write-offs only touch the signed-in user's own exact token.

## How Solana Mobile is used
- **Official template:** the Android project in `app/` starts from Solana Mobile's `kotlin-compose-minimal` template, created with `npx solana-mobile@0.6.0 create` (template commit `6a270d2`, merged in commit `3dbe7e6`). The CLI output is in [`docs/template-create-output.txt`](docs/template-create-output.txt).
- **Seeker Connect / Mobile Wallet Adapter:** sign-in uses the template's Seeker Connect setup (`seeker-connect` 0.2.0), which runs on Mobile Wallet Adapter. On a Seeker that is the Seeker Wallet. On other Android phones it is any MWA wallet, such as Phantom or Solflare. Connect and sign happen in one wallet session (`transact { signMessages }`).
- **Read-only:** the only thing you sign is a one-time sign-in message from our server. It is free and moves no funds. The app never holds keys, never signs transactions and never trades with real funds.
- **Solana dApp Store:** Netro Pocket 1.4.2 is live on the Solana dApp Store. The APK is also on the [latest release](../../releases/latest).

## Screenshots
Screenshots from the app will be added here.

## Build the APK
Requirements: JDK 17 or newer and the Android SDK (platform 37, as set by the template; the Android Gradle plugin downloads it if missing). Run Gradle from `app/`.
```
cd app
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug                      # unsigned debug build
POCKET_KEYSTORE=/path/to/your.jks POCKET_KS_PASS=... ./gradlew assembleRelease
```
The output is `app/app/build/outputs/apk/`. The release signing key is not in this repo.

## License
MIT
