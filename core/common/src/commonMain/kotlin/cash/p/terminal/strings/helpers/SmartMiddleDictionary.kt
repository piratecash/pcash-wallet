package cash.p.terminal.strings.helpers

internal class SmartMiddleTrie(
    val children: IntArray,
    val isWord: BooleanArray,
) {
    fun child(node: Int, letterIndex: Int): Int = children[node * ALPHABET_SIZE + letterIndex]

    companion object {
        const val ALPHABET_SIZE = 26
    }
}

internal object SmartMiddleDictionary {

    private const val CONTEXT_MARGIN = 3

    val trie: SmartMiddleTrie by lazy { buildTrieFrom(RAW_WORDS, initialCapacity = 4200) }
    private val blockedTrie: SmartMiddleTrie by lazy { buildTrieFrom(BLOCKED_WORDS, initialCapacity = 640) }
    private val blockedSubstringTrie: SmartMiddleTrie by lazy {
        buildTrieFrom(BLOCKED_SUBSTRINGS, initialCapacity = 384)
    }

    internal fun isBlocked(text: String): Boolean = isBlockedRange(text, 0, text.length)

    internal fun isBlockedRange(body: String, start: Int, end: Int): Boolean {
        if (end <= start) return false
        if (hasBlockedNumericPattern(body, start, end)) return true
        if (matchesTrieExact(blockedTrie, body, start, end, 0)) return true
        for (s in start until end) {
            if (findBlockedSubstringEnd(body, s, end, 0) != -1) return true
        }
        return false
    }

    internal fun isBlockedWithContext(body: String, start: Int, end: Int): Boolean {
        if (isBlockedRange(body, start, end)) return true
        val ctxStart = (start - CONTEXT_MARGIN).coerceAtLeast(0)
        val ctxEnd = (end + CONTEXT_MARGIN).coerceAtMost(body.length)
        for (s in ctxStart until end) {
            if (findBlockedSubstringEnd(body, s, ctxEnd, 0) > start) return true
        }
        return false
    }

    internal fun wordList(): List<String> =
        RAW_WORDS.split(' ', '\n', '\r', '\t').filter { it.isNotEmpty() }

    private fun hasBlockedNumericPattern(body: String, start: Int, end: Int): Boolean {
        var sixRun = 0
        for (i in start until end) {
            if (body[i] == '6') {
                sixRun++
                if (sixRun >= 3) return true
            } else {
                sixRun = 0
            }
            if (i + 3 < end && body.regionMatches(i, "6969", 0, 4)) {
                return true
            }
        }
        return false
    }

    private fun matchesTrieExact(
        trie: SmartMiddleTrie,
        body: String,
        pos: Int,
        end: Int,
        node: Int,
    ): Boolean {
        if (pos == end) return trie.isWord[node]
        return stepTrieWithLeet(trie, body, pos, node) { nextPos, nextNode ->
            if (matchesTrieExact(trie, body, nextPos, end, nextNode)) end else -1
        } != -1
    }

    private fun findBlockedSubstringEnd(
        body: String,
        pos: Int,
        end: Int,
        node: Int,
    ): Int {
        if (blockedSubstringTrie.isWord[node]) return pos
        if (pos >= end) return -1
        return stepTrieWithLeet(blockedSubstringTrie, body, pos, node) { nextPos, nextNode ->
            findBlockedSubstringEnd(body, nextPos, end, nextNode)
        }
    }

    private inline fun stepTrieWithLeet(
        trie: SmartMiddleTrie,
        body: String,
        pos: Int,
        node: Int,
        onNext: (Int, Int) -> Int,
    ): Int {
        val c = body[pos]
        return if (c in 'a'..'z' || c in 'A'..'Z') {
            val lower = if (c in 'A'..'Z') (c.code + 32).toChar() else c
            val next = trie.child(node, lower - 'a')
            if (next != -1) onNext(pos + 1, next) else -1
        } else {
            stepLeetDigit(trie, pos, node, c, onNext)
        }
    }

    private inline fun stepLeetDigit(
        trie: SmartMiddleTrie,
        pos: Int,
        node: Int,
        c: Char,
        onNext: (Int, Int) -> Int,
    ): Int = when (c) {
        '0' -> stepLetter(trie, pos, node, 'o', onNext)
        '3' -> stepLetter(trie, pos, node, 'e', onNext)
        '4' -> stepLetter(trie, pos, node, 'a', onNext)
        '5' -> stepLetter(trie, pos, node, 's', onNext)
        '7' -> stepLetter(trie, pos, node, 't', onNext)
        '8' -> stepLetter(trie, pos, node, 'b', onNext)
        '1' -> {
            val asI = stepLetter(trie, pos, node, 'i', onNext)
            if (asI != -1) asI else stepLetter(trie, pos, node, 'l', onNext)
        }
        else -> -1
    }

    private inline fun stepLetter(
        trie: SmartMiddleTrie,
        pos: Int,
        node: Int,
        letter: Char,
        onNext: (Int, Int) -> Int,
    ): Int {
        val next = trie.child(node, letter - 'a')
        return if (next != -1) onNext(pos + 1, next) else -1
    }

    private class TrieBuilder(private var capacity: Int) {
        private var children = IntArray(capacity * SmartMiddleTrie.ALPHABET_SIZE) { -1 }
        private var isWord = BooleanArray(capacity)
        private var nodeCount = 1

        fun insert(source: String, start: Int, end: Int) {
            var node = 0
            for (i in start until end) {
                val idx = source[i] - 'a'
                if (idx !in 0 until SmartMiddleTrie.ALPHABET_SIZE) return
                var next = children[node * SmartMiddleTrie.ALPHABET_SIZE + idx]
                if (next == -1) {
                    next = allocateNode()
                    children[node * SmartMiddleTrie.ALPHABET_SIZE + idx] = next
                }
                node = next
            }
            isWord[node] = true
        }

        fun build(): SmartMiddleTrie = SmartMiddleTrie(
            children = children.copyOf(nodeCount * SmartMiddleTrie.ALPHABET_SIZE),
            isWord = isWord.copyOf(nodeCount),
        )

        private fun allocateNode(): Int {
            if (nodeCount >= capacity) {
                val newCap = capacity * 2
                children = children.copyOf(newCap * SmartMiddleTrie.ALPHABET_SIZE).also { arr ->
                    arr.fill(-1, capacity * SmartMiddleTrie.ALPHABET_SIZE)
                }
                isWord = isWord.copyOf(newCap)
                capacity = newCap
            }
            return nodeCount++
        }
    }

    private fun buildTrieFrom(raw: String, initialCapacity: Int): SmartMiddleTrie {
        val builder = TrieBuilder(initialCapacity)
        var i = 0
        val len = raw.length
        while (i < len) {
            while (i < len && raw[i] <= ' ') i++
            val start = i
            while (i < len && raw[i] > ' ') i++
            if (i > start) builder.insert(raw, start, i)
        }
        return builder.build()
    }

    private val BLOCKED_WORDS = """
        amk anal anus arsch arse arses ass asses bimbo bitch bite bljat blyat boner boob boobs booby
        bugger caca caral chink chinks cholo clit clits cock cocks con coon coons crap craps cuck cucks
        culo cum cums cunt cunts cyka dago dagos dick dicks dildo dyke dykes fag faggot faggy fags fck
        fick foda fotze fuc fuck fucks fuk fuks gip gipsy gook gooks got gypsy heeb hell hentai hoe hoes
        homo homos honky horny hui hure huy idiot isis jap japs jizz kaka khuy kike kikes kkk kraut
        krauts lesbo lezbo loser merda merde milf milfs nazi nazis negro nig niga nigas nigg nigga
        nigger nigr nigra nip nips nude nudes orgy orospu paki pakis pedo pedos pene penis pidor pikey
        pimp pimps pipi piss pizda poop porn porns porra prick pussy puta pute putin puto queer queers
        rape raped rapes rapist retard scum scums semen sex sexes sexy shag shags shit shits sht sik
        skank slag slags slut sluts spaz spazz sperm spic spics suka tard tards tit tits titty tosser
        tranny twat twats vagina wank wanker whore whores wog wogs wop wops xxx yid yids yob yobs
    """.trimIndent()

    private val BLOCKED_SUBSTRINGS = """
        anal arsch bitch bite bljat blyat boob caca chink clit cock coon crap cuck culo cunt cyka dick
        dildo dyke fag fck fick foda fotze fuck fuk gook hitl hure jizz kaka kike kkk lesb merda merde
        nazi niga nigg nigr orospu paki pedo peni pidor pipi piss pizda poop porn prick puta puto rape
        retar scum sexy shit slut spic suka tard twat vagin wank whore wog wop xxx yid
    """.trimIndent()

    private val RAW_WORDS = """
        abc ace act ada add age aid aim air amp ant app apt arc ark arm art ash ask atm axe bad bag ban
        bar bat bay bch bed bee bet bid big bin bio bit bnb boo bot bow box boy bsc btc bud bug bun bus
        buy bye cab cam cap car cat cod cop cow cpu cry cup cut dad dai dam dao day def den dev dex dig
        dim dip dna doc dog dot dry dye ear eat eco egg ego end era eth eve eye fan far fax fee few fit
        fix fly fog fox fry fun gap gas gem get gig gin gps gpu guy gym ham hat hay hen hex hey hip hit
        hop hot hub hug hum hut ice icy ink ion jam jar jay jet job jog joy jpg jug key kid kit lab lag
        lap law lay led leg let lid lie lip lit log lol lot low ltc mad man map mar mat max med men met
        mid mix mob mod mom mop mud mug mum nap net new nft non nut odd oil old one opt owe pan par pat
        pay pdf pen pet pie pin pit png pop pot pro rad rat raw ray red ref row run sad sax sea sec sei
        sip sir sit six ski sky sms sol son sos sui sum sun sys tag tan tao tap tax tea ten tic tie til
        tip ton top tor tot tow toy trx two ufo usd van vip web wed wet win won woo wow xlm xmr xrp yay
        yep yin yum zap zec zen zig zip zoo able acid acre aged aide ally also arch area army atom aunt
        auto avax away axis baby back bait bake bald ball balm band bank bare bark barn base bath bead
        beak beam bean bear beat beef been beep beer beet bell belt bend bent best beta bias bike bill
        bind bird blue boat body bold bolt bond bone book boom boot bore born boss both bowl brow buck
        buff bulb bulk bull burn busy buzz byte cafe cage cake calf call calm came camp cane cape card
        care carp cart case cash cast cave cefi cell cent chat chef chip chop cite city clay clip club
        clue coal coat code coil coin cola cold comb come cone cook cool cope copy cord core corn cosa
        cost crew crop cube cure cute dapp dare dark dart dash data date dawn deal dean dear debt deck
        deed deem deep deer defi demo dent deny desk dial dice diet dime dirt disc dish disk dive dock
        doer does doge doll dome done door dose dove down drag draw drew drip drop drum dual duck duke
        dull dump dust duty each earn ease east easy echo edge edit else epic euro even ever exam exec
        exit expo face fact fade fair fall fame fang fare farm fast fate fear feat feed feel feet fell
        felt file fill film find fine fire firm fish fist five flag flap flat flew flex flip flop flow
        foam foil fold folk fond font food foot ford fore fork form fort foul four free frog from fuel
        full fund fuse gain game gate gave gear gene gift giga girl give glad glue goal goat gold golf
        gone gong good gown grab gray grew grey grid grim grin grip grow hail hair half hall halo halt
        hand hang hard harm hash have head heal heap hear heat heel held help herb here hero hide high
        hike hill hind hint hire hiss hold hole home hood hook hoop hoot hope horn hose host hour huge
        hung hunt hurt hush icon idea idle inch info into iron item jade jail jazz jean join joke jump
        june junk jury just keen keep kept keys kick kids kilo kind king kiss kite kiwi knee knew knit
        knob knot know lace lack lady lake lama lamb lamp land lane last late lava lazy lead leaf leak
        lean leap left lend lens lent less lied lies life lift like limb lime limo limp line link lion
        lips list lite live load loaf loan lock logo lone long look loom loop lose loud love luck lung
        lynx made maid mail main make male mall mama many maps mars mash mask mass mast mate math maze
        meal mean meat meet mega melt meme menu mess mice mild mile milk mill mime mind mine mini mint
        miss mist mode mood moon more moss most move much must mute nail name nano navy near neat neck
        need nest news newt next nice nine node none noon nose note once only onto open oven over pace
        pack page paid pain pair pale palm park part pass past path peak pear peek pick pile pill pine
        ping pink pint pipe plan play plot plug plum plus poem poet poke pole poll pond pool poor port
        pose post puff pull puma pump pure push quit race rack rage rail rain rank rare rate read rent
        rest rice rich ride ring ripe rise road rock rode role roll roof room root rope rose rule rush
        said sail sale salt same sand sats save scan scar seal seat seed seek seem seen self sell send
        sent sign silk sill sing sink site size skin skip slow snow soap sock soda sofa soft soil sold
        sole some song soon sort soul soup spin spot star stat stay stem step stop such suit sure swap
        swim sync tail take tale talk tall tame tang tank tape task taxi team tear tech teen tell temp
        tend tens tent term test text than that them then they thin this thus tick tide tied tier tile
        till tilt time tiny tire told toll tone took tool tour town toys tram trap tray tree trim trio
        trip tron trot tuba tube tuck tuna tune turf turn twig twin type typo tyre undo unit unto upon
        urge used user vary vase vast veil vein vent verb very vest veto vial vibe vice view vine visa
        volt vote wage wail wait wake walk wall wand wane want ward ware warm warn wash watt wave wbtc
        weak wear week weld well went wept were west what when whoa whom wick wide wife wild will wilt
        wind wine wing wink wipe wire wise wish with woke wolf wood woof wool word wore work worm worn
        wrap yard yarn yawn yeah year yell yoga yoke yolk york your yoyo zany zeal zero zest zinc zing
        zone zoom about above actor acute added admit adopt adult after again agent agree ahead alarm
        album alert alike alive allow alone along alpha alter among anger angle angry apart apple apply
        arena argue arise array aside asset audio audit avoid award aware badly baker bases basic basis
        beach began begin begun being below bench birth black blame block board boost booth bound brace
        brain brand bread break breed brief bring broad broke brown build built burns buyer cable carry
        catch cause chain chair chart chase cheap check chess chest chief child chose civil claim class
        clean clear click clock close coach coast cocoa codec coins comet could count court cover craft
        crash cream crime cross crowd crown curve cyber cycle daily dance dated dealt debut decaf delay
        delta depth doing doubt dozen draft drama drawn dream dress drink drive drove eager early earth
        eight elite emoji empty enemy enjoy enter entry equal ether event every exact exist extra faded
        faith fault fiber field fifth fifty fight final first fixed flash fleet floor fluid focus force
        forth forty forum found frame frank fresh front fruit fully funds funny gamma giant given glass
        globe going grace grade grand grant grass great green gross group grown guard guess guest guide
        happy heart heavy hence horse hotel house human ideal image index inner input issue joint judge
        known label large laser later laugh layer learn lease least leave legal lemon level light limit
        links lives local logic loose lower lucky lunch lying magic major maker mango march maria match
        maybe mayor meant media metal might minor mints minus mixed model money month moral motor mount
        mouse mouth movie music needs never newly night nodes noise north noted novel nurse occur ocean
        offer often omega orbit order other ought paint panda panel paper party peace pearl peter phase
        phone photo piano piece pilot pitch pizza place plain plane plant plate point pools pound power
        press price pride prime print prior prize proof proud prove proxy queen quick quiet quite radio
        raise range rapid ratio reach react ready refer relay right rival river robin robot rough round
        route royal rural scale scene scope score sends sense serve seven shall shape share sharp sheet
        shelf shell shift shirt shock short shown sight sigma since sixth sixty sized skill sleep slide
        small smart smile smoke solid solve sorry sound south space spare speak speed spend spent split
        spoke sport staff stage stake stand start state steam steel stick still stock stone stood store
        storm story stuck study stuff style sugar suite super swaps sweet table taken taste taxes teach
        teeth thank their theme there these thick thing think third those three threw throw tiger tight
        times tired title today token topic total touch tough tower track trade train treat trend trial
        tried tries truck truly truth turbo twice under union unity until upper upset urban usage usual
        value vault video visit vital voice waste watch water whale wheel where which while white whole
        whose woman women world worry worse worst worth would wound write wrote yield young youth zebra
        access advice advise afford agency agenda amount animal annual answer anyone anyway appeal
        appear arrive artist aspect assess assist assume attend author autumn avenue backed backup
        barrel basket battle beauty became become behalf belief belong better bishop border bottle
        bottom bought branch breath bridge bright broken budget burden bureau button camera cannot
        carbon career castle casual caught center centre chance change charge choice choose chosen
        church circle client closed closer coffee column combat coming common comply copper corner
        cosmos costly county couple course covers create credit crisis crypto custom damage dealer
        debate decade decide decode deface defeat defend define degree demand depend deputy desert
        design desire detail detect device differ dinner direct doctor dollar domain double driven
        driver duhast easily eating editor effect effort eighth emerge empire employ enable ending
        energy engage engine enough ensure entire entity equity escape estate events evolve exceed
        excuse expand expect expert export extend extent fabric facade facing factor fairly fallen
        family famous father fellow female figure filing finger finish fiscal flight flying follow
        forced forest forget formal format former foster fought fourth friend future garden gather
        gender global golden ground growth guilty handed handle happen header health height hidden
        holder impact import income indeed injury inside intend intent invest island jersey junior
        labour latest latter launch lawyer leader league leaves ledger legacy length lesson letter
        lights likely linked liquid listen little living losing luxury mainly making manage manner
        manual margin marine marked market martin master matter mature medium member memory mental
        merger method middle mining minute mirror mobile modern modest module moment monero mother
        motion moving museum mutual myself narrow nation native nature nearby nights nobody normal
        notice notion number object obtain office offset online option oracle orange origin output
        oxford packed palace parent partly patent patrol patron paying people period permit person
        phrase picked pirate planet player please plenty pocket police policy prefer pretty prince
        prison profit public pursue raised random rarely rating reader really reason recall recent
        record reduce reform regard regime region relate relief remain remote remove repair repeat
        replay report rescue resort result retail retain return reveal review reward riding ripple
        rising robust rolled rubber ruling safety salary sample saving saying scheme school screen
        search season second secret sector seeing select seller senior series server settle severe
        should signal signer silent silver simple simply single sister slight smooth social solana
        solemn sought source speech spirit spoken spread spring square stable status steady strain
        strand stream street stress strict strike string strong struck studio submit sudden suffer
        summer summit supply surely survey switch symbol system taking talent target taught tenant
        tender tennis thanks theory thirty thrown ticket timber timing tissue travel treaty trying
        twelve twenty unable unique united unlike update upload urgent useful valley varied vendor
        vision visual volume wallet wealth weekly weight window winner winter wonder worker writer
        yellow
    """.trimIndent()
}
