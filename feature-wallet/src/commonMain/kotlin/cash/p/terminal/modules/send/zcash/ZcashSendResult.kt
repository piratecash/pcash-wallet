package cash.p.terminal.modules.send.zcash

import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_sapling_paused_queued
import cash.p.zcash.BroadcastResult

/** A node that pauses Sapling refuses the payment, but the SDK keeps resending it and another node may take it. */
internal fun BroadcastResult.toSendResult(): SendResult =
    if (saplingFrozen) SendResult.SentButQueued(message, Res.string.zcash_sapling_paused_queued)
    else SendResult.Sent(message)
