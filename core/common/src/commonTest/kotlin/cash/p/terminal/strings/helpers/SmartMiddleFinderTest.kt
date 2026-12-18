package cash.p.terminal.strings.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import kotlin.time.TimeSource

class SmartMiddleFinderTest {

    @Test
    fun find_figmaExemplars_matchesExpectedFragments() {
        val repeatAddr = "0x4c1D9e2Fa0b1c27777d3e4f5a6Bb39e0C2a1"
        val repeatMatch = requireNotNull(SmartMiddleFinder.find(repeatAddr))
        assertEquals("7777", repeatAddr.substring(repeatMatch.startIndex, repeatMatch.endIndexExclusive))

        val coffeeAddr = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0"
        val coffeeMatch = requireNotNull(SmartMiddleFinder.find(coffeeAddr))
        assertEquals("c0ffee", coffeeAddr.substring(coffeeMatch.startIndex, coffeeMatch.endIndexExclusive))
    }

    @Test
    fun find_ticketExemplar_matchesDuhast() {
        val addr = "1234567890ashdgahjsgduhastdjhasgd1234567890"
        val match = requireNotNull(SmartMiddleFinder.find(addr))
        assertEquals("duhast", addr.substring(match.startIndex, match.endIndexExclusive))
    }

    @Test
    fun format_isDeterministicAndIdenticalAcrossAllModes() {
        val samples = listOf(
            "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0",
            "1234567890ashdgahjsgduhastdjhasgd1234567890",
            "0x4200000000000000000000000000000000000006",
            "bitcoincash:qp49r2k9x87777z3m1n4p5q6r7s8t9u0lrhf",
            "6VjKq2xP9z7777vB7QwZrK8F3kK141w2sD",
        )
        for (address in samples) {
            val first = SmartMiddleFinder.find(address)
            val second = SmartMiddleFinder.find(address)
            assertEquals(first, second)

            val std = SmartMiddleFinder.formatShortened(address, smartMiddleEnabled = true, compact = false)
            val cmp = SmartMiddleFinder.formatShortened(address, smartMiddleEnabled = true, compact = true)
            val full = SmartMiddleFinder.formatFull(address, smartMiddleEnabled = true)

            requireNotNull(std.highlight)
            assertEquals(std.highlight, cmp.highlight)
            assertEquals(std.highlight, full.highlight)
            assertEquals(address, full.before + full.highlight + full.after)
        }
    }

    @Test
    fun splitSmartMiddlePrefix_recognizesPrefixSchemesAndBech32() {
        assertEquals(
            "bitcoincash:" to "qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a",
            splitSmartMiddlePrefix("bitcoincash:qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a"),
        )
        assertEquals("bchtest:" to "qq2nlqa", splitSmartMiddlePrefix("bchtest:qq2nlqa"))
        assertEquals("ecash:" to "qpm2qsznhks", splitSmartMiddlePrefix("ecash:qpm2qsznhks"))
        assertEquals("ltcmweb1" to "qq2nlqa9876", splitSmartMiddlePrefix("ltcmweb1qq2nlqa9876"))
        assertEquals("thor1" to "9a8b7c6d5e", splitSmartMiddlePrefix("thor19a8b7c6d5e"))
        assertEquals("maya1" to "9a8b7c6d5e", splitSmartMiddlePrefix("maya19a8b7c6d5e"))
        assertEquals(
            "bc1q" to "xy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh",
            splitSmartMiddlePrefix("bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh"),
        )
        assertEquals("bc1p" to "5d7rjq7g6r5", splitSmartMiddlePrefix("bc1p5d7rjq7g6r5"))
        assertEquals("ltc1q" to "m3h2k9p8z7x6", splitSmartMiddlePrefix("ltc1qm3h2k9p8z7x6"))
        assertEquals("ltc1p" to "m3h2k9p8z7x6", splitSmartMiddlePrefix("ltc1pm3h2k9p8z7x6"))
        assertEquals("tex1" to "s2m3n4p5q6", splitSmartMiddlePrefix("tex1s2m3n4p5q6"))
        assertEquals("tu1" to "tj66abcde", splitSmartMiddlePrefix("tu1tj66abcde"))
        assertEquals("zu1" to "tj66abcde", splitSmartMiddlePrefix("zu1tj66abcde"))
        assertEquals("zs1" to "yc4sgtfwwzz", splitSmartMiddlePrefix("zs1yc4sgtfwwzz"))
        assertEquals("bc1" to "other", splitSmartMiddlePrefix("bc1other"))
        assertEquals("ltc1" to "other", splitSmartMiddlePrefix("ltc1other"))
        assertEquals("bnb1" to "gr39z2k4", splitSmartMiddlePrefix("bnb1gr39z2k4"))
        assertEquals("u1" to "abc123", splitSmartMiddlePrefix("u1abc123"))
        assertEquals("t1" to "abc123", splitSmartMiddlePrefix("t1abc123"))
        assertEquals("t3" to "abc123", splitSmartMiddlePrefix("t3abc123"))
        assertEquals("0x" to "7a3B", splitSmartMiddlePrefix("0x7a3B"))

        val rawHex = "a".repeat(64)
        assertEquals("0:" to rawHex, splitSmartMiddlePrefix("0:$rawHex"))
        assertEquals("-1:" to rawHex, splitSmartMiddlePrefix("-1:$rawHex"))

        for (tonPrefix in listOf("EQ", "UQ", "kQ", "0Q", "Ef", "Uf", "kf", "0f")) {
            val ton = tonPrefix + "A".repeat(46)
            assertEquals(tonPrefix to "A".repeat(46), splitSmartMiddlePrefix(ton))
        }
        assertEquals("" to "eq" + "A".repeat(46), splitSmartMiddlePrefix("eq" + "A".repeat(46)))
    }

    @Test
    fun splitSmartMiddlePrefix_recognizesSingleCharChainPrefixes() {
        assertEquals(
            "1" to "A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
            splitSmartMiddlePrefix("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"),
        )
        assertEquals(
            "3" to "J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy",
            splitSmartMiddlePrefix("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy"),
        )
        assertEquals(
            "L" to "M8f2k9p8z7x6y5w4v3u2t1s2r3q4p5n6m",
            splitSmartMiddlePrefix("LM8f2k9p8z7x6y5w4v3u2t1s2r3q4p5n6m"),
        )
        assertEquals(
            "M" to "L8f2k9p8z7x6y5w4v3u2t1s2r3q4p5n6m",
            splitSmartMiddlePrefix("ML8f2k9p8z7x6y5w4v3u2t1s2r3q4p5n6m"),
        )
        assertEquals(
            "6" to "VjKq2xP9z7777vB7QwZrK8F3kK141w2sD",
            splitSmartMiddlePrefix("6VjKq2xP9z7777vB7QwZrK8F3kK141w2sD"),
        )
        assertEquals(
            "T" to "Qn9Y2khEsLJW1ChVWFMSMeRDow5KcbLFr",
            splitSmartMiddlePrefix("TQn9Y2khEsLJW1ChVWFMSMeRDow5KcbLFr"),
        )

        val stellarC = "C" + "A".repeat(55)
        assertEquals("C" to "A".repeat(55), splitSmartMiddlePrefix(stellarC))
        val stellarG = "G" + "B".repeat(55)
        assertEquals("G" to "B".repeat(55), splitSmartMiddlePrefix(stellarG))
        val stellarM = "M" + "C".repeat(68)
        assertEquals("M" to "C".repeat(68), splitSmartMiddlePrefix(stellarM))

        val monero4 = "4" + "A".repeat(94)
        assertEquals("4" to "A".repeat(94), splitSmartMiddlePrefix(monero4))
        val monero8 = "8" + "B".repeat(105)
        assertEquals("8" to "B".repeat(105), splitSmartMiddlePrefix(monero8))
    }

    @Test
    fun find_excludesHead10AndTail10AcrossChainPrefixes() {
        // thor1: "coffee" starts at body index 5 -> overlaps protected first 10 body chars -> excluded
        val thorProtected = "thor1abcd9coffee7k2m3n4p5q6r7s8t9u0"
        val thorMatch = SmartMiddleFinder.find(thorProtected)
        assertTrue(thorMatch == null || thorMatch.startIndex >= "thor1".length + 10)

        // Zcash Sapling: wwzz sits inside first 10 body chars -> excluded
        val zcashSapling = "zs1yc4sgtfwwzz2m3n4p5q6r7s8t9u0v1w2x3y4"
        val zsMatch = SmartMiddleFinder.find(zcashSapling)
        assertTrue(zsMatch == null || zsMatch.startIndex >= "zs1".length + 10)

        // Zcash rev-2 unified: tu1 prefix, tj66 Compact head4
        val zcashTu1 = "tu1tj66k9m2n37777p4q5r6s7t8u9v0w1x2"
        val tu1Compact = SmartMiddleFinder.formatShortened(zcashTu1, smartMiddleEnabled = true, compact = true)
        assertEquals("tu1tj66…", tu1Compact.before)
        assertEquals("7777", tu1Compact.highlight)
        assertEquals("", tu1Compact.scheme)

        // Litecoin MWEB: ltcmweb1 prefix in scheme, qq2n Compact head4
        val ltcMweb = "ltcmweb1qq2nlqa8f3z4x57777p9k2m3n4q5r6s7t8"
        val mwebCompact = SmartMiddleFinder.formatShortened(ltcMweb, smartMiddleEnabled = true, compact = true)
        assertEquals("ltcmweb1", mwebCompact.scheme)
        assertEquals("qq2n…", mwebCompact.before)
        assertEquals("7777", mwebCompact.highlight)

        // PirateCash/Cosanta P2SH: 6 prefix, VjKq Compact head4, 10th body char '7' protected -> matches "777" not "7777"
        val pirateP2sh = "6VjKq2xP9z7777vB7QwZrK8F3kK141w2sD"
        val pirateMatch = requireNotNull(SmartMiddleFinder.find(pirateP2sh))
        assertEquals("777", pirateP2sh.substring(pirateMatch.startIndex, pirateMatch.endIndexExclusive))
        assertEquals(11, pirateMatch.startIndex)
        val pirateCompact = SmartMiddleFinder.formatShortened(pirateP2sh, smartMiddleEnabled = true, compact = true)
        assertEquals("6VjKq…", pirateCompact.before)
        assertEquals("777", pirateCompact.highlight)

        // TON masterchain Ef: Ef prefix, _dJM Compact head4
        val tonMaster = "Ef_dJMSh8riPi37777k9m2n3p4q5r6s7t8u9v0w1x2y3z4a5"
        val tonCompact = SmartMiddleFinder.formatShortened(tonMaster, smartMiddleEnabled = true, compact = true)
        assertEquals("Ef_dJM…", tonCompact.before)
        assertEquals("7777", tonCompact.highlight)

        // Raw TON 0: and -1:
        val rawTon0 = "0:1a4f9c2b8e5d71a97777b3e8c4a2f6d194e7b2c5a8f3d6e1b9c4a7f2e5d8b1c3"
        val rawTonMatch = requireNotNull(SmartMiddleFinder.find(rawTon0))
        assertEquals("7777", rawTon0.substring(rawTonMatch.startIndex, rawTonMatch.endIndexExclusive))

        val rawTonNeg = "-1:1234567890abcdefc0ffee1234567890abcdef1234567890abcdef12345678"
        val rawTonNegMatch = requireNotNull(SmartMiddleFinder.find(rawTonNeg))
        assertEquals("c0ffee", rawTonNeg.substring(rawTonNegMatch.startIndex, rawTonNegMatch.endIndexExclusive))

        // 56-char Stellar contract C...
        val stellarContract = "CB23456789ABCDCAFE234567EFGHJKLMNPQRSTUV2345672345672345"
        assertEquals(56, stellarContract.length)
        val stellarMatch = requireNotNull(SmartMiddleFinder.find(stellarContract))
        assertEquals("CAFE", stellarContract.substring(stellarMatch.startIndex, stellarMatch.endIndexExclusive))
    }

    @Test
    fun find_zeroPaddedContract_capsHighlightTo6CharsIdenticallyAcrossModes() {
        val contract = "0x4200000000000000000000000000000000000006"
        val match = requireNotNull(SmartMiddleFinder.find(contract))
        val matched = contract.substring(match.startIndex, match.endIndexExclusive)
        assertEquals("000000", matched)
        assertEquals(6, matched.length)

        val std = SmartMiddleFinder.formatShortened(contract, smartMiddleEnabled = true, compact = false)
        val cmp = SmartMiddleFinder.formatShortened(contract, smartMiddleEnabled = true, compact = true)
        val full = SmartMiddleFinder.formatFull(contract, smartMiddleEnabled = true)
        assertEquals("000000", std.highlight)
        assertEquals("000000", cmp.highlight)
        assertEquals("000000", full.highlight)
        assertEquals("0x4200000000…", std.before)
        assertEquals("…0000000006", std.after)
        assertEquals("0x4200…", cmp.before)
        assertEquals("…0006", cmp.after)
    }

    @Test
    fun find_shortAddresses_returnsNull() {
        assertNull(SmartMiddleFinder.find("0x1234567890abcdef12345678")) // 24 body chars
        assertNull(SmartMiddleFinder.find("0x123456"))
        assertNull(SmartMiddleFinder.find(""))

        val compactMedium = SmartMiddleFinder.formatShortened(
            "0x1234567890ab",
            smartMiddleEnabled = true,
            compact = true,
        )
        assertNull(compactMedium.highlight)
        assertEquals("0x1234…", compactMedium.before)
        assertEquals("90ab", compactMedium.after)

        val compactTiny = SmartMiddleFinder.formatShortened("0x1234", smartMiddleEnabled = true, compact = true)
        assertNull(compactTiny.highlight)
        assertEquals("0x1234", compactTiny.before)
        assertEquals("", compactTiny.after)
    }

    @Test
    fun find_ultraLongAddresses_isBoundedAndFast() {
        // Use a realistic mixed body > 3200 chars with a match in the central 96 chars
        val leftPad = "9q8w7e6r5t".repeat(158)
        val rightPad = "4z3x2c1v0b".repeat(158)
        val beamLike = leftPad + "pirate" + rightPad
        assertTrue(beamLike.length > 3100)

        val mark = TimeSource.Monotonic.markNow()
        val match = requireNotNull(SmartMiddleFinder.find(beamLike))
        val elapsed = mark.elapsedNow()

        val fragment = beamLike.substring(match.startIndex, match.endIndexExclusive)
        assertEquals("pirate", fragment)
        assertTrue("Expected < 100ms, was $elapsed", elapsed.inWholeMilliseconds < 100)

        // Zcash UA > 140 chars
        val zcashUa = "u1" + "q2w3e4r5t6".repeat(6) + "coffee" + "z9x8c7v6b5".repeat(7)
        val uaMatch = requireNotNull(SmartMiddleFinder.find(zcashUa))
        assertEquals("coffee", zcashUa.substring(uaMatch.startIndex, uaMatch.endIndexExclusive))
    }

    @Test
    fun find_neverSpansSeparators() {
        val tonUnderscore = "EQ1234567890co_ffee23456789012345678901234567890"
        val match1 = SmartMiddleFinder.find(tonUnderscore)
        if (match1 != null) {
            val text = tonUnderscore.substring(match1.startIndex, match1.endIndexExclusive)
            assertTrue(!text.contains('_') && !text.contains('-') && !text.contains(':'))
        }

        val tonDash = "UQ1234567890ca-fe1234567890123456789012345678901"
        val match2 = SmartMiddleFinder.find(tonDash)
        if (match2 != null) {
            val text = tonDash.substring(match2.startIndex, match2.endIndexExclusive)
            assertTrue(!text.contains('_') && !text.contains('-') && !text.contains(':'))
        }
    }

    @Test
    fun find_pureNoiseFallback_returnsNull() {
        assertNull(SmartMiddleFinder.find("0x1a2b3c4d5e6fjsgd7a8b9c0d1e2f3a4b5c6d7e8f"))
        assertNull(SmartMiddleFinder.find("bc1q9x8z7q6k5pxqzk4m3n2p1q9r8s7t6u5v"))
        assertNull(SmartMiddleFinder.find("1Kx9M4pQ2z7WvBkm8RjH3nT6yF5cG9dL2x"))
    }

    @Test
    fun find_leetSpeakRules_enforcedStrictly() {
        val positives = mapOf(
            "0x1234567890c0ffee9a8b7c6d5e4f3a2b1c0d9e8f" to "c0ffee",
            "0x12345678909c0de99a8b7c6d5e4f3a2b1c0d9e8f" to "c0de",
            "0x12345678909f00d99a8b7c6d5e4f3a2b1c0d9e8f" to "f00d",
            "0x12345678909def199a8b7c6d5e4f3a2b1c0d9e8f" to "def1",
            "0x12345678909c0dec9a8b7c6d5e4f3a2b1c0d9e8f" to "c0dec",
            "1Kx9M4pQ2zRca5h8RjH3nT6yF5cG9dL2xZ" to "ca5h",
            "1Kx9M4pQ2zRf1re8RjH3nT6yF5cG9dL2xZ" to "f1re",
            "1Kx9M4pQ2zRm00n8RjH3nT6yF5cG9dL2xZ" to "m00n",
        )
        for ((addr, expected) in positives) {
            val m = requireNotNull(SmartMiddleFinder.find(addr)) { "Expected match for $expected in $addr" }
            assertEquals(expected, addr.substring(m.startIndex, m.endIndexExclusive))
        }

        // Security-verdict words must not be highlighted as trust/warning cues
        for (verdict in listOf("5afe", "safe", "trust", "scam", "fake", "fraud", "valid")) {
            val addr = "1Kx9M4pQ2zR${verdict}8RjH3nT6yF5cG9dL2xZ"
            val m = SmartMiddleFinder.find(addr)
            assertTrue(
                "Verdict word '$verdict' should not be highlighted",
                m == null || !addr.substring(m.startIndex, m.endIndexExclusive).equals(verdict, ignoreCase = true),
            )
        }

        // Clean visual repeat beats ambiguous 2-digit leet substitutions (11ed/1d1e)
        val compete = "0x1a2b3c4d5e11ed977779a8b7c6d5e4f3a2b1c0d"
        val competeMatch = requireNotNull(SmartMiddleFinder.find(compete))
        assertEquals("7777", compete.substring(competeMatch.startIndex, competeMatch.endIndexExclusive))

        // EIP-55 checksum casing must not change the selected anchor for an EVM address
        val evmLower = "0x1a2b3c4d5ecafe99beef9a8b7c6d5e4f3a2b1c0d"
        val evmChecksum = "0x1a2b3c4d5eCaFe99beef9a8b7c6d5e4f3a2b1c0d"
        assertEquals(SmartMiddleFinder.find(evmLower), SmartMiddleFinder.find(evmChecksum))

        // Negative: 1057 ("lost") has 0 real letters, b055 ("boss") has only 1 real letter, 3-char leet rejected
        assertNull(SmartMiddleFinder.find("0x1a2b3c4d5e1057f6a7b8c9d0e1f2a3b4c5d6e7f8"))
        assertNull(SmartMiddleFinder.find("0x1a2b3c4d5eb055f6a7b8c9d0e1f2a3b4c5d6e7f8"))
        assertNull(SmartMiddleFinder.find("0x1a2b3c4d5ec0t7f6a7b8c9d0e1f2a3b4c5d6e7f8"))
        assertNull(SmartMiddleFinder.find("0x1a2b3c4d5e5un7f6a7b8c9d0e1f2a3b4c5d6e7f8"))
    }

    @Test
    fun find_visualPatternsAndDisabledFormatting_behaveCorrectly() {
        val seqAddr = "0x1a2b3c4d5e12345678f6a7b8c9d0e1f2a3b4c5d6"
        val seqMatch = requireNotNull(SmartMiddleFinder.find(seqAddr))
        assertEquals("234567", seqAddr.substring(seqMatch.startIndex, seqMatch.endIndexExclusive))

        val pairAddr = "0x1a2b3c4d5e9009f6a7b8c9d0e1f2a3b4c5d6e7f8"
        val pairMatch = requireNotNull(SmartMiddleFinder.find(pairAddr))
        assertEquals("9009", pairAddr.substring(pairMatch.startIndex, pairMatch.endIndexExclusive))

        val disabledStd = SmartMiddleFinder.formatShortened(
            "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0",
            smartMiddleEnabled = false,
            compact = false,
        )
        assertNull(disabledStd.highlight)
        assertEquals("0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0".shorten(), disabledStd.before)

        val disabledCmp = SmartMiddleFinder.formatShortened(
            "bitcoincash:qp49r2k9x87777z3m1n4p5q6r7s8t9u0lrhf",
            smartMiddleEnabled = false,
            compact = true,
        )
        assertNull(disabledCmp.highlight)
        assertEquals("bitcoincash:", disabledCmp.scheme)
        assertEquals("qp49…m1n4…", disabledCmp.before)
        assertEquals("lrhf", disabledCmp.after)

        val disabledFull = SmartMiddleFinder.formatFull(
            "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0",
            smartMiddleEnabled = false,
        )
        assertNull(disabledFull.highlight)
        assertEquals("0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0", disabledFull.before)
    }

    @Test
    fun find_seededRandomAddresses_reasonableHitRateAndFastLatency() {
        val rng = Random(42)
        val hexChars = "0123456789abcdef"
        val base58Chars = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        val bech32Chars = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        val base64UrlChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"

        fun randomString(alphabet: String, length: Int): String =
            buildString(length) { repeat(length) { append(alphabet[rng.nextInt(alphabet.length)]) } }

        val batch = buildList {
            repeat(300) { add("0x" + randomString(hexChars, 40)) }
            repeat(300) { add("1" + randomString(base58Chars, 33)) }
            repeat(300) { add("bc1q" + randomString(bech32Chars, 38)) }
            repeat(300) { add("EQ" + randomString(base64UrlChars, 46)) }
        }

        var hits = 0
        val mark = TimeSource.Monotonic.markNow()
        for (addr in batch) {
            val match = SmartMiddleFinder.find(addr)
            if (match != null) {
                hits++
                val fragLen = match.endIndexExclusive - match.startIndex
                assertTrue("Invalid length $fragLen for $addr", fragLen in 3..6)
            }
        }
        val elapsed = mark.elapsedNow()

        assertTrue("Expected < 1500ms for 1200 addresses, was $elapsed", elapsed.inWholeMilliseconds < 1500)
        assertTrue("Expected some hits on 1200 addresses, got $hits", hits in 100..1150)
    }

    @Test
    fun dictionary_curatedSizeAndZeroBlockedWords() {
        val words = SmartMiddleDictionary.wordList()
        assertTrue("Expected 1950..2200 words, got ${words.size}", words.size in 1950..2200)
        assertEquals("Dictionary must have no duplicates", words.size, words.toSet().size)
        val invalidShape = words.filter { it.length !in 3..6 || it.any { c -> c !in 'a'..'z' } }
        assertTrue("Invalid dictionary entries: $invalidShape", invalidShape.isEmpty())
        val blockedHits = words.filter { SmartMiddleDictionary.isBlocked(it) }
        assertTrue("Found blocked dictionary entries: $blockedHits", blockedHits.isEmpty())
    }

    @Test
    fun find_offensiveWordsAndSlurSyllables_areNeverHighlighted() {
        val slurFragments = listOf(
            "wogs", "wops", "fags", "cunt", "shit", "fuck", "nazi", "spic",
            "5h1t", "c0ck", "n1ga", "nazik", "wogsa", "faguk", "shita", "cunte",
            "con", "bite", "b17e", "got", "xxx", "xxxxxx", "caca", "poop", "p00p",
            "pipi", "8008", "666", "6969", "sexy", "hure", "culo", "foda", "merde",
            "puta", "pidor", "bitch", "rape",
        )
        for (fragment in slurFragments) {
            val address = "0x9q8w7e6r5t${fragment}z9x8c7v6b5n4m3k2j1h0"
            val match = SmartMiddleFinder.find(address)
            if (match != null) {
                val highlighted = address.substring(match.startIndex, match.endIndexExclusive)
                assertFalse(
                    "Should never highlight inside '$fragment', got '$highlighted'",
                    SmartMiddleDictionary.isBlocked(highlighted) ||
                        highlighted.lowercase().contains(fragment.lowercase()) ||
                        fragment.lowercase().contains(highlighted.lowercase()),
                )
            }
        }
        assertFalse(SmartMiddleDictionary.isBlocked("pass"))
        assertFalse(SmartMiddleDictionary.isBlocked("night"))
        assertFalse(SmartMiddleDictionary.isBlocked("entity"))
    }
}
