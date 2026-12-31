package cash.p.terminal.network.data

/** Address of our crash intake. Needed before Koin starts, so it does not go through [EncodedSecrets]. */
val CRASHES_DSN: String by lazy {
    Decoder(NetworkEnvironment(applicationId = "cash.p.terminal", isDebug = false)).decode(
        "GBcVAxsXX1pTWw1RS0BRQEZOWUZXAlhZWkYEFUtIHgtEVRYAAxBRTDAFTA8IEEVfAgESBAcXF05f"
    )
}
