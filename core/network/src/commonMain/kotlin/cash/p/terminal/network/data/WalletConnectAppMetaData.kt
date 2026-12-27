package cash.p.terminal.network.data

/** What a dApp sees about this wallet in a WalletConnect session. */
object WalletConnectAppMetaData {
    const val NAME = "pcash"
    const val URL = "p.cash"
    const val ICON = "https://raw.githubusercontent.com/piratecash/pcash-wallet-ios/master/UnstoppableWallet/" +
        "UnstoppableWallet/AppIcon.xcassets/AppIcon.appiconset/p.cash_1024.png"

    val relayServerUrl: String
        get() = "wss://relay.walletconnect.com?projectId=${EncodedSecrets.WALLET_CONNECT_V2_KEY}"
}
