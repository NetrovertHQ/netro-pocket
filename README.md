# Netro Pocket

A native Android companion app for [Netro Signal](https://t.me/netrosignal_bot) practice traders. Netro Signal is a Telegram bot with 1,500+ users. Its practice mode lets you trade alerts with fake money. Netro Pocket puts your practice record in your pocket.

Built in December 2026 for the **Superteam x CoinGecko Long Tail hackathon (Seeker track)**.

## What it does
- **Sign in with your Solana wallet** through Mobile Wallet Adapter (Seeker's wallet, Phantom, Solflare). Connecting and signing happen in one wallet hand-off. The server checks the ed25519 signature on a one-time nonce. Signing is free and moves no funds.
- **Link your Telegram account** with a one-time code from the bot that lasts 15 minutes (`/pocket` or the app's "Open Telegram" button). Copy the code and come back, and the app fills it in by itself.
- **Your practice record**: balance, closed PnL, win rate, which alert types work for you (Call Pumps, Launches, Dex Paid), your best and worst trade, and tips.
- **Open bags priced live by CoinGecko**, using onchain token prices on Solana, Base, Ethereum, BNB, Robinhood Chain, Elysium, HyperEVM and more.
- **Write off dead bags**: bags without a CoinGecko price get a "Write off" button. First the bot checks its own live price for the token. If that's OK, the bag closes at $0 through the bot's own `/writeoff`, which adds no cash and is logged as a -100% trade.
- **Market**: BTC, SOL, ETH and BNB prices plus the total crypto market cap, from CoinGecko.
- **Big-move nudges**: local notifications when an open bag moves 15, 25 or 50 points since the last nudge.

Pocket doesn't check tokens or show verdict cards, because that's the bot's job. It never holds keys and never places real trades.

## Data attribution
Prices and market data come from the **[CoinGecko API](https://www.coingecko.com/en/api?utm_source=netropocket&utm_medium=referral)**. Every data screen in the app shows "by CoinGecko" with the CoinGecko mark. The CoinGecko key lives only on our server and is never shipped in the APK.

## Install (judges)
1. Download `NetroPocket-1.0.1.apk` from the [latest release](../../releases/latest).
2. On your Seeker or any Android 8+ phone, open the file and allow installs from this source.
3. You need a Solana wallet app with Mobile Wallet Adapter (Seeker's built-in wallet, Phantom or Solflare).
4. Open Netro Pocket, tap **Connect wallet**, approve in your wallet, then tap **Open Telegram** to get your link code from @netrosignal_bot.

## How it fits together
```
Android app (Kotlin, Jetpack Compose, MWA)
   │  HTTPS
   ▼
pocketapi.py  (own service, read-only on bot data, CoinGecko proxy, wallet sign-in, link codes)
   │  signed request files (HMAC, 60 s expiry)
   ▼
pocketq.py inside the Netro Signal bot process → practice.writeoff (same lock and rules as the /writeoff command)
```
- `app/`: the Android app (minSdk 26, targetSdk 35, `mobile-wallet-adapter-clientlib-ktx` 2.0.7).
- `server/pocketapi.py`: the API, which runs behind nginx HTTPS at `/pocket/api/`.
- `server/pocketlink.py`: signed, short-lived link codes, shared by the bot and the API.
- `server/pocketq.py`: the request queue the bot runs, so practice writes never race live trades.
- `tests/`: end-to-end and offline tests.

## Build the APK
Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35).
```
cd app
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug                      # unsigned debug build
POCKET_KEYSTORE=/path/to/your.jks POCKET_KS_PASS=... ./gradlew assembleRelease
```
The output is `app/app/build/outputs/apk/`. The release signing key is not in this repo.

## License
MIT
