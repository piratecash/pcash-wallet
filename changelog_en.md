## 🚀 Version 2.6.271 Update
_Release date: December 30, 2026_

### 🔒 Security and Privacy

- **Added private Zcash history lookup (PIR)**
  Enable Private lookup in Zcash blockchain settings to look up history for transparent and post-quantum addresses without sending the addresses to the server in plain text. A compatible server is required. If lookup fails, the app won't switch to public requests without your approval. The transactions themselves remain public. The Zcash SDK was updated to 1.9.2.

- **Added protection against accidental duplicate transfers after a connection loss**
  On Solana, TON, Stellar, Monero, and EVM networks, the app checks whether a transfer reached the network. If the result is unclear, it warns that the transfer may have been sent and prevents a resend from the same screen.

- **Fixed Tangem backup card verification before a reset**
  On Android, the app only allows a backup card to be reset after verifying that it belongs to the selected wallet.

### ⚙️ Improvements

- **Added a warning about a possible pause in Sapling withdrawals**
  Wallets holding funds in the Sapling pool can show a warning. It lists the proposed date and explains that you can move funds to your own ZEC Unified address in advance. The app doesn't move funds automatically.

- **Minimum swap amounts now apply per centralized provider**
  If an amount is below one provider's minimum, the app can still request quotes from others. This limit doesn't apply to DEX swaps.

- **Swap provider and Markets availability can change without an app update**
  The list of centralized providers and fixed-rate availability can update without reinstalling the app. Existing swaps remain in your history and their statuses continue to update.

### 🖥️ Desktop

- **Fixed theme consistency**
  The send screen and other screens now follow the theme selected in the app. On Linux, System mode also follows system theme changes without restarting the app.

## 🚀 Version 2.5.270 Update
_Release date: December 29, 2026_

### ✨ New Features

- **Added fixed-rate swaps**
  Choose a fixed rate for eligible pairs and amounts through ChangeNOW and Baltex. Before you confirm, the app shows the terms and how the quote compares with the floating rate. Fixed a quote error that could occur when entering an amount in fiat. Swap details for supported providers include support contacts and an option to copy the order ID.

- **Added a satoshi display option for Bitcoin**
  Choose BTC or sats in Display Options. The setting applies to amounts on the Bitcoin network, including balances, history, sending, receiving, and fees.

- **Added system-level protection for wallet data on macOS**
  The first time you open P.CASH after updating, it automatically moves your local wallet data to a protected container. macOS restricts other apps’ access to this data. P.CASH does not need Full Disk Access. Apple has notarized the Mac app, which requires macOS 15 or later.

### ⚙️ Improvements

- **New Zcash wallets sync faster the first time**
  New software wallets start scanning near their creation date. Saved restore heights are unchanged. Re-enabling Monero also preserves the wallet's original creation height.

- **Updated the Monero core to 0.18.5.5**
  Fixed rare crashes when syncing restored wallets or opening a wallet on Windows. If a node stops responding, the app can open the wallet with saved data instead of waiting indefinitely. Also fixed Monero startup when the app language is Persian.

- **Adjusted fee handling on Robinhood Chain**
  The priority fee defaults to zero. You can still set it manually. Transaction confirmation is unavailable while the fee is recalculating.

- **Improved Markets**
  The calculator in Finance now links to the full staking screen for the selected coin. Staking labels are consistent, and the Markets settings button matches the other active controls.

- **Improved memo handling for TRON transactions**
  If a swap provider supplies a prepared transaction with a memo, the app preserves it and includes the extra charge in the total fee.

### 🐛 Fixes

- **Improved WalletConnect swap confirmations**
  Requests with additional actions no longer look like ordinary swaps. Before you confirm, the app shows the contract call details, including the contract address and any native coin attached to the request.

- **Fixed connection library compatibility issues**
  Resolved a library conflict that could prevent WalletConnect from starting in installed desktop builds. Custom EVM nodes using WebSocket (`wss://`) work again on Android.

- **Fixed missing history and balances for BTC, BCH, LTC, and DOGE, and missing TRC-20 balances**
  The first sync after updating fills in missing transactions without restoring your wallet again. TRC-20 balances update even on addresses without TRX or when TronGrid history is unavailable.

- **Fixed statuses and fees in TON history**
  Transfer and swap statuses update even if confirmation data arrives late. Unspent TON returned by a contract no longer appears as a separate incoming transfer or inflates the fee. Contract call details show the amount sent and the destination address.

- **Expired Solana transfers no longer stay pending**
  If a transfer expires without reaching the network, the app marks it as failed.

- **Swaps stay in history if the connection drops during payment**
  If the result is unknown, the order ID and swap status stay in history. A new attempt creates a new order instead of reusing the previous one.

- **Fixed pending THORChain and Maya swap history**
  Swaps paid with RUNE or CACAO now appear in transaction history even if the network doesn't respond or you close the screen during sending.

- **Fixed balance visibility in Markets and Staking**
  On the In Wallet tab, tap the total or flip your phone to hide or show balances again. When enabled in security settings, the flip gesture also works on the PIRATE, COSA, and wDASH staking screens.

### 🖥️ Desktop

- **Added Ledger support over USB on macOS, Windows, and Linux**
  Connect your Ledger, view balances and history, receive funds, and confirm outgoing transactions on the device for supported networks.

- **Added WalletConnect**
  Connect dApps on supported EVM networks and Stellar using a QR code or link, manage sessions, and approve signing or transaction requests.

- **Added app update checks**
  The app notifies you when a new version is available and shows the release notes and download link for your operating system. Installation is manual.

- **Fixed emoji display in release notes on Linux**
  The DEB package now depends on an emoji font so release notes don't show empty squares in place of emoji.

## 🚀 Version 2.4.269 Update
_Release date: December 23, 2026_

### ✨ New Features

- **Redesigned Markets**
  Browse All Coins, Favorites, and In Wallet with customizable metrics and redesigned coin pages. Compare two coins on a chart or convert amounts between crypto and fiat currencies. The news feed and Platforms widget have been removed.

- **Redesigned staking for PIRATE, COSA, and wDASH**
  One screen now shows an interactive earnings chart and payout history with status updates. Past payouts remain visible after you withdraw your coins. For wDASH, the app now shows DASH masternode pool details.

- **Added software wallet import to Tangem Wallet 2.0**
  You can import a supported wallet with an English BIP-39 recovery phrase onto Tangem cards from wallet settings. You need a wallet backup and at least two blank cards. The app checks that addresses match and lists any incompatible assets.

- **Added manual asset sorting for Premium**
  Drag coins and tokens into your preferred order on the main screen. The order is saved separately for each wallet.

### ⚙️ Improvements

- **Added optional Tangem card verification when opening a wallet**
  Enable this setting to require a scan of your primary or backup card before viewing balances and history after unlocking the app or switching to the wallet.

- **Unstoppable swaps now use NEAR routes only**
  Existing swaps remain in your history and their statuses continue to update. Other swap providers are unchanged.

- **Added ZEC PQ information to Coin Manager**
  The Zcash address guide now notes that PQ transactions are public and that after NU8, Sapling addresses can only receive transfers from other Sapling addresses.

- **Made it easier to enter your own randomness when creating a wallet**
  The input buttons stay visible above the list, so you don't have to scroll back up after each coin flip or dice roll.

### 🐛 Fixes

- **Incoming payments no longer show an input address as the sender**
  History rows for incoming BTC, LTC, BCH, DOGE, DASH, XEC, PIRATE, and COSA payments no longer show an input address. Expand the Inputs section in the transaction details to see the full list.

- **Improved error handling on TRON**
  If the app can't estimate the network fee, it explains why and prevents you from confirming the transfer or swap. Transactions rejected by the network are not shown as sent.

- **Fixed a crash when opening the coin picker for sending**
  The app no longer closes when opening the coin picker from the Send or Donate screen.

- **Fixed back navigation from the emergency transfer report**
  When you open the report in the source wallet, going back returns you to that same wallet.

## 🚀 Version 2.3.268 Update
_Release date: December 19, 2026_

### ✨ New Features

- **Added post-quantum Zcash addresses (ZEC PQ)**
  Software wallets with a recovery phrase can receive and spend ZEC using a PQ address. These payments are public. You can shield funds from your PQ address to your own ZEC Unified address. ZEC PQ sync requires a compatible server, and the feature is not yet available on Ledger or Trezor.

- **Added emergency fund transfers**
  From wallet settings, you can move available assets to another wallet in P.CASH. The report shows which transfers succeeded, which are waiting for confirmation, and which assets couldn't be moved and why.

- **Added Ledger recovery phrase import without the device**
  Choose “Ledger recovery phrase” in the advanced restore settings to recreate the same Monero, Solana, and TON addresses in a software wallet.

- **Added wallet creation from your own random inputs or a password**
  Advanced settings let you generate a BIP-39 phrase from coin flips, dice rolls, card draws, or a password. Automatic wallet creation is still recommended for most users.

- **Added an option to exclude an asset from the portfolio total**
  The asset and its balance stay visible. You can include it in the total again at any time.

- **Added Baltex as a swap provider**

### ⚙️ Improvements

- **Redesigned the swap screen**
  Enter how much you want to send or receive in crypto or fiat. If you can't continue, the form explains why next to the amount fields. The review screen shows the asset networks, network fee, and total to be debited.

- **Added Smart Middle address highlighting**
  Transaction lists and details highlight the same middle segment for each address. This helps you compare addresses, but doesn't replace checking the full address. You can turn it off in the address poisoning protection settings.

- **Monero now shows available funds separately from funds awaiting confirmation**
  Transaction details show confirmation progress. Only funds you can already spend count towards the send or swap amount.

- **Alternative swap address suggestions now cover more than Zcash**
  For BTC, LTC, BCH, and TON, the app can suggest a different address type on the same network if it finds a quote for your amount. The address type changes only if you choose it.

- **Centralized swap providers are no longer checked for amounts below $1**
  Decentralized swap (DEX) rules are unchanged.

- **Improved Bitcoin and Litecoin address validation**
  When you enter a P2MR address, the app recognizes it and explains that sending to this address type isn't supported yet.

### 🐛 Fixes

- **Fixed incorrect Premium loss warnings**
  Token approvals no longer count as spending. If a transaction leaves at least one of the legacy Premium requirements met, the app no longer warns that you'll lose Premium.

- **Corrected the Bitcoin Taproot warning for Ledger**
  The warning now checks both the device model and its Bitcoin app version: 2.2.10 or later for Nano S, and 2.6.0 or later for other supported models.

- **Fixed Tangem rescanning issues**
  The NFC session now closes properly when you cancel a scan, put the app in the background, or move the card away from the phone.

- **Fixed TON tokens added by contract address**
  Tokens added with an address in `0:…` format stay visible after a restart. Adding the same address in another format won't create a duplicate, and unfinished two-step swaps retain the correct token.

- **Fixed a startup crash on Android devices without USB host support**
  The app now opens on devices without USB host support, including some virtual devices.

## 🚀 Version 2.2.267 Update
_Release date: December 14, 2026_

### ✨ New Features

- **Added encrypted comments on TON**
  Supported wallets can encrypt comments on TON, Jetton, and NFT transfers so only the sender and recipient can read them. If encryption fails, the app won't send the comment in plain text unless you turn encryption off.

- **Added swap provider search**
  Search transaction history by exchange or DEX name, regardless of capitalization. Searching by provider name works when that name is saved in the swap history.

- **Added transaction and history rescans**
  On Ethereum, BNB Smart Chain, other EVM networks, TON, and Stellar, you can reload one transaction from its details or rescan the entire network history, including tokens, from the asset settings. Locally created transactions, memos, and partner swap history are preserved.

### 🔒 Security and Privacy

- **Prevented duplicate transfers from repeated taps**
  Tapping the confirmation button again no longer starts a second transfer while the first is in progress or after it has been sent.

- **Prevented accidental TRON resends after a connection loss**
  If the result of a TRX or TRC-20 transfer is unclear, the app looks for the transaction on-chain. If it can't confirm the outcome, it asks you to check your history and prevents a resend from the same screen. The same applies to swaps from TRON.

- **Fixed the calculator icon changing unexpectedly**
  The calculator icon now stays in place when opening Duress Mode or a hidden wallet.

- **Updated database libraries**
  Updated the SQLite and SQLCipher libraries used by Bitcoin and related networks, Zcash, and BEAM. BEAM wallets open faster after the first launch with the updated database.

- **Added a Bitcoin Taproot warning for Ledger**
  When sending, swapping, or speeding up BTC from a Taproot address, the app warns if the Bitcoin app on Ledger is older than 2.6.0 or its version is not yet known. Ledger Nano S shows a separate warning.

### ⚙️ Improvements

- **Updated the Zcash SDK to 1.7.0 for NU8 compatibility**
  The update prepares ZEC syncing and sending for NU8 activation at block 3,685,000. After activation, syncing requires a compatible lightwalletd server, and signing on Ledger requires Zcash app version 3.12.0 or later. Sapling-only addresses can only be paid from Sapling funds; the donation address was switched to a Unified Address. Post-quantum payments are not yet supported.

- **Updated Premium eligibility and added reserve protection**
  After the transition, activating Premium under the new terms requires $100 worth of PIRATE and $100 worth of COSA. Wallets that met the previous requirements at the cutoff keep those terms as long as they continue to meet at least one of them. The app shows how much you can spend without losing Premium, and the maximum amount can leave your reserve intact when sending or swapping.

- **Added clearer explanations of address formats and networks**
  The asset info dialog now explains Litecoin address formats, including MWEB, and the options available for Bitcoin, Bitcoin Cash, Zcash, TON, PIRATE, and COSA.

- **Added address suggestions for swaps into Zcash**
  If there are no offers for the selected ZEC address format, the app checks other formats and offers the ones with available quotes.

- **Improved delivery options for pending DASH and other Bitcoin-family transactions**
  Transaction details show the delivery status. If the network hasn't accepted the payment, you can retry the same signed transaction without creating a new payment or copy it to broadcast from another device.

- **Added support for sending shielded ZEC to TEX addresses**
  When sending online from a supported software wallet, the app handles the payment in two steps. The payment appears as one entry in transaction history with the combined fee.

- **Added haptic feedback to calculator keys**
  Key presses trigger a short vibration on supported phones when touch feedback is enabled in system settings.

- **Improved Monero sync recovery on Trezor**
  If the device locks, the app prompts you to unlock it and resumes syncing automatically afterward.

### 🐛 Fixes

- **Fixed background transaction notifications on Android**
  Periodic notifications no longer require reopening the app and entering the regular PIN after Android closes the app process, as long as the system allows background activity. Existing restrictions for hidden wallets and Duress Mode still apply.

- **Replaced error codes with readable messages**
  This applies to errors such as failed swaps, transaction speed-ups or cancellations, and token activation.

- **Fixed Monero restore after an interrupted first sync**
  If the app is closed before the first block loads, syncing starts from the selected restore date or height when reopened. If this issue already left your balance and history empty, set the correct restore height again.

### 🖥️ Desktop

- **Added Trezor support over USB on macOS, Windows, and Linux**
  Connect your wallet, verify addresses, send and swap assets, and sign messages on supported networks. Monero is supported on Trezor Safe 5.

- **Short actions now open in dialogs**
  Password confirmations, pickers, and help open over the current screen. Enter confirms input and Esc closes the dialog. Dialogs also close correctly after returning from another screen, and a minimum window size keeps the layout usable.

- **Fixed a Zcash rescan error with Trezor on Windows**
  If an earlier error left the database unreadable, the app now rebuilds it and syncs from the saved restore height.

- **Fixed a crash when creating or importing a Monero wallet on Windows**

- **Fixed a startup crash on Debian 13**

- **Fixed swap percentage buttons and recovery phrase suggestions**
  Percentage buttons fill in the swap amount, and clicking a suggested word inserts it into the recovery field.

- **Standardized installers for desktop test builds**
  Installers are available as standalone files. Windows builds upgrade the existing installation and create shortcuts, and bundled Tor runs correctly in the Linux package.

- **Updated the desktop terms of use**
  They now describe the app password and security risks relevant to computers.

- **Restored the P.CASH icon on Windows and Linux**
  The app icon appears in the window and taskbar, and in the application menu on Linux.

## 🚀 Version 2.1.266 Update
_Release date: December 3, 2026_

### ✨ New Features

- **Added a calendar to transaction history**
  Jump to a date or view transactions within a date range in both the main history and individual asset screens. Search works within the selected period, and “Back to latest” restores the full history.

- **Added support for Solana Token-2022 tokens**
  PUMP, USDP, xStocks, and other tokens using this standard now show correct balances and history and can be sent. Previously enabled tokens update automatically without reimporting the wallet.

### 🔒 Security and Privacy

- **Fixed handling of multiple WalletConnect requests**
  When requests arrive in succession, each approval or rejection is sent to the request shown on that screen. Stellar signing is now available only after the website check is complete.

### ⚙️ Improvements

- **Improved startup and balance screen performance**
  The coin list appears sooner, with fewer delays when opening assets or switching wallets. Fixed the balance screen freezing while processing the prompt to add GRAM.

- **Improved TRON connection reliability**
  When TronGrid is unavailable, the app automatically switches to a backup node for balances, fee estimates, and sending. Transaction history still depends on TronGrid availability.

- **Improved Tor connections on slow networks**
  A connection error is shown only after two minutes without progress, rather than two minutes after connecting starts.

- **Clarified token fee warnings**
  Warnings identify the fee coin, its network, and the available balance so users know which asset to top up.

### 🐛 Fixes

- **Fixed a startup crash on some devices running Android 12 or later**
  The app opens even when the system has not granted permission to hide overlays from other apps.

- **Improved Monero transaction history stability**
  Prevented overlapping history updates that could cause a rare app crash.

- **Fixed token swap fee estimates and balance checks**
  TRC-20 fee estimates account for sending to a fresh swap deposit address. Insufficient network coin balances for TON, EVM, and Solana token swaps are reported before an order is created; TRC-20 swaps show a warning. Also fixed SOL balance checks when sending tokens and endless loading after an EVM fee calculation error.

- **Fixed available Zcash balances after sending**
  Funds reserved by an unconfirmed transaction are no longer included in the available balance on the asset and main wallet screens.

- **Fixed Stellar transaction history**
  Payments with conversion, swaps, and token transfers through Soroban show amounts and the correct operation type.

- **Fixed amounts and copying in transaction details**
  Cryptocurrency amounts retain all significant digits. Copying a hidden transaction ID or address copies the full value instead of asterisks while keeping it hidden on screen.

- **Fixed history search and date selection**
  Opening search in asset history no longer resets the scroll position. Year lists no longer overlap calendar days in Zcash and Monero date pickers.

- **Fixed ETF chart dates and Pirate.Blog news times**
  Chart trading days no longer shift with the time zone, and news publication times are handled correctly.

- **Fixed the extended private key screen tooltip**
  The account number explanation is shown instead of an empty dialog.

### 🖥️ Desktop

- **Added Tor and TON Connect**
  Tor is available on Apple Silicon Macs and Linux x64; Windows is not yet supported. Litecoin MWEB and BEAM connect outside Tor. TON apps can be connected by scanning a QR code or pasting a link.

- **Added the Premium login journal**
  Supports successful, unsuccessful, and Duress login records, webcam selfies, a separate journal password, automatic cleanup, and contact deletion using a dedicated password.

- **Added application menus and keyboard shortcuts**
  Common wallet actions, tab switching, balance hiding, and refresh are available through menus and the keyboard.

- **Improved initial wallet setup**
  Users can choose a language before entering a password. Creating a wallet with a weak password or no password requires a separate warning and explicit acceptance of the risk.

- **Expanded history and scanner features**
  Added transaction auto-hide, password-protected access to full history, offline transaction QR recognition, and reminders in settings. TON receive addresses are available before synchronization completes.

- **Fixed Zcash synchronization on macOS**
  No separate library installation through Homebrew is required.

- **Updated the Java runtime in Windows and Linux builds**
  Installers use a version containing a security fix.

## 🚀 Version 2.0.265 Update
_Release date: November 23, 2026_

### ✨ New Features

- **Added Ledger hardware wallet support over USB**
  Users can create Ledger wallets, add supported networks, verify addresses, and confirm operations on the device. Supported networks include the Bitcoin family, EVM networks and tokens, Solana, TRON, Stellar, TON, THORChain, transparent and unified Zcash addresses, and Monero. Monero synchronization works through the connected Ledger and recovers after interruptions, while the transparent Zcash address matches Ledger Live. Swaps, offline signing, and WalletConnect are available where supported.

- **Added Bitcoin message signing**
  Users can prove ownership of a BTC address without sending a transaction. Standard BIP-137 and BIP-322 formats are supported according to the address type and hardware wallet capabilities.

- **Expanded the staking income chart**
  It now shows the coin ticker and historical income value in the user's currency. Users can switch between coin amounts, currency values, or both.

### 🔒 Security and Privacy

- **Strengthened WalletConnect phishing protection**
  The app warns about known scam sites, domain mismatches, and unverified sites. The unsafe blind hash signing method `eth_sign` is no longer supported.

- **Added transaction details for TON Connect and Stellar WalletConnect**
  Recipients, amounts, and assets are shown before confirmation. Unknown or potentially dangerous actions include an additional warning.

- **Added protection against overlays from other apps**
  Third-party floating windows can no longer cover wallet screens or transaction confirmations.

- **Improved clipboard protection for recovery phrases and private keys**
  Copied secrets are marked as sensitive and automatically removed after 60 seconds without affecting content copied afterward.

- **Isolated TON Connect sessions in Duress Mode**
  The list now shows only sessions belonging to wallets available at the current protection level.

- **Improved file backup reliability**
  A backup is marked as saved only after the file is written successfully. If writing fails, the backup reminder remains visible.

- **Added protection against malicious TON NFTs**
  Before sending or burning a suspicious NFT, the app checks the expected result and warns when the NFT would remain in the wallet while the fee is lost.

### ⚙️ Improvements

- **Accelerated Zcash synchronization**
  Full wallet restoration is approximately 2.3 times faster with a direct connection. Recovery from short chain reorganizations was improved, and temporary input reservations can no longer lock funds indefinitely.

- **Improved transaction history search**
  Partial words and operation names now return consistent results across every tab. Long histories can be searched further for older matching transactions.

- **Added TRON Energy and Bandwidth details**
  Send and swap screens show available and required resources, the expected TRX fee, and address activation costs. Transaction details show the actual resource usage.

- **Improved TON NFT display**
  The reason for restricted images is now shown, the official P.CASH collection is recognized correctly, and sent NFTs are marked as created by this wallet.

- **Improved wallet management and interface consistency**
  Deleted wallets disappear immediately, Shamir wallets provide quick access to backup, extra whitespace is removed from wallet names, passcode creation titles are clearer, and coin icons use a consistent circular background.

### 🐛 Fixes

- **Fixed EVM node rejection handling**
  Transactions rejected by a node are no longer reported as successfully sent.

- **Fixed navigation after sending a transaction**
  After a successful operation, the app returns to the asset screen or asset list instead of reopening the send form.

- **Fixed balance and error display during swaps**
  Hidden balances remain hidden in asset selection lists, and a temporary insufficient balance error no longer appears while the fee is being recalculated.

- **Fixed a rare crash involving real-time transaction notifications in the background**
