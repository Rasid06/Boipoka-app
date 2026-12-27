package com.example.data.language

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

data class OfflineDictEntry(
    val word: String,
    val translation: String,
    val partOfSpeech: String,
    val definition: String
)

/**
 * Genuine 100% local on-device English <-> Bangla Offline Dictionary for BoiPoka Studio v13.
 *
 * Strictly zero network requests and zero unofficial scraping endpoints:
 * - Instant 0ms local lookup for curated literary, academic, and high-frequency words.
 * - Normalizes punctuation and common plural/past inflections when exact match is absent.
 * - Online sentence/passage translation is routed honestly through Firebase AI Logic with
 *   explicit connectivity checks ("Internet Required" when offline and uncached).
 */
object OfflineDictionary {

    val e2b: Map<String, OfflineDictEntry> = mapOf(
        "ephemeral" to OfflineDictEntry("ephemeral", "ক্ষণস্থায়ী, স্বল্পস্থায়ী", "adjective", "Lasting for a very short time."),
        "ubiquitous" to OfflineDictEntry("ubiquitous", "সর্বব্যাপী, সর্বত্র বিরাজমান", "adjective", "Present, appearing, or found everywhere."),
        "resilience" to OfflineDictEntry("resilience", "স্থিতিস্থাপকতা, সহনশীলতা", "noun", "The capacity to recover quickly from difficulties; toughness."),
        "ameliorate" to OfflineDictEntry("ameliorate", "উন্নত করা, সংশোধন করা", "verb", "Make something bad or unsatisfactory better."),
        "eloquent" to OfflineDictEntry("eloquent", "বাকপটু, সুবক্তা", "adjective", "Fluent or persuasive in speaking or writing."),
        "pragmatic" to OfflineDictEntry("pragmatic", "বাস্তববাদী, প্রায়োগিক", "adjective", "Dealing with things sensibly and realistically."),
        "ambiguous" to OfflineDictEntry("ambiguous", "দ্ব্যর্থক, অস্পষ্ট", "adjective", "Open to more than one interpretation."),
        "ambiguity" to OfflineDictEntry("ambiguity", "দ্ব্যর্থতা, অস্পষ্টতা", "noun", "The quality of being open to more than one interpretation."),
        "benevolent" to OfflineDictEntry("benevolent", "পরোপকারী, দয়ালু", "adjective", "Well meaning and kindly."),
        "candid" to OfflineDictEntry("candid", "অকপট, স্পষ্টভাষী", "adjective", "Truthful and straightforward; frank."),
        "diligent" to OfflineDictEntry("diligent", "পরিশ্রমী, অধ্যবসায়ী", "adjective", "Having or showing care and conscientiousness in one's work."),
        "empathy" to OfflineDictEntry("empathy", "সহমর্মিতা, সমানুভূতি", "noun", "The ability to understand and share the feelings of another."),
        "fortitude" to OfflineDictEntry("fortitude", "মানসিক দৃঢ়তা, সাহস", "noun", "Courage in pain or adversity."),
        "gregarious" to OfflineDictEntry("gregarious", "মিশুক, সঙ্গপ্রিয়", "adjective", "Fond of company; sociable."),
        "harbinger" to OfflineDictEntry("harbinger", "অগ্রদূত, পূর্বাভাস", "noun", "A person or thing that announces or signals the approach of another."),
        "inevitable" to OfflineDictEntry("inevitable", "অনিবার্য, অবশ্যম্ভাবী", "adjective", "Certain to happen; unavoidable."),
        "juxtaposition" to OfflineDictEntry("juxtaposition", "পাশাপাশি স্থাপন, তুলনা", "noun", "Two things placed close together with contrasting effect."),
        "lucid" to OfflineDictEntry("lucid", "প্রাঞ্জল, সুস্পষ্ট", "adjective", "Expressed clearly; easy to understand."),
        "meticulous" to OfflineDictEntry("meticulous", "অতিযত্নশীল, খুঁতখুঁতে", "adjective", "Showing great attention to detail; very careful and precise."),
        "nostalgia" to OfflineDictEntry("nostalgia", "অতীত স্মৃতিকাতরতা", "noun", "A sentimental longing or wistful affection for the past."),
        "obscure" to OfflineDictEntry("obscure", "অস্পষ্ট, অখ্যাত", "adjective", "Not discovered or known about; uncertain."),
        "paradox" to OfflineDictEntry("paradox", "আপাতবিরোধী সত্য, কূটাভাস", "noun", "A seemingly absurd or self-contradictory statement that may prove well founded."),
        "quintessential" to OfflineDictEntry("quintessential", "সর্বোৎকৃষ্ট, আদর্শস্বরূপ", "adjective", "Representing the most perfect or typical example of a quality."),
        "serendipity" to OfflineDictEntry("serendipity", "সৌভাগ্যক্রমে প্রাপ্তি", "noun", "The occurrence of happy or beneficial events by chance."),
        "tenacious" to OfflineDictEntry("tenacious", "দৃঢ়প্রতিজ্ঞ, নাছোড়বান্দা", "adjective", "Tending to keep a firm hold of something."),
        "vindicate" to OfflineDictEntry("vindicate", "নির্দোষ প্রমাণ করা, সমর্থন করা", "verb", "Clear someone of blame or suspicion."),
        "adversity" to OfflineDictEntry("adversity", "বিপদ, দুর্দশা, প্রতিকূলতা", "noun", "Difficulties; misfortune."),
        "aesthetic" to OfflineDictEntry("aesthetic", "নান্দনিক, সৌন্দর্যবোধক", "adjective", "Concerned with beauty or the appreciation of beauty."),
        "alleviate" to OfflineDictEntry("alleviate", "উপশম করা, লাঘব করা", "verb", "Make suffering or a problem less severe."),
        "altruism" to OfflineDictEntry("altruism", "পরার্থপরতা, নিঃস্বার্থপরতা", "noun", "Selfless concern for the well-being of others."),
        "anomaly" to OfflineDictEntry("anomaly", "ব্যতিক্রম, অসঙ্গতি", "noun", "Something that deviates from what is standard or expected."),
        "apathy" to OfflineDictEntry("apathy", "উদাসীনতা, অনীহা", "noun", "Lack of interest, enthusiasm, or concern."),
        "arduous" to OfflineDictEntry("arduous", "কষ্টসাধ্য, শ্রমসাধ্য", "adjective", "Involving or requiring strenuous effort."),
        "articulate" to OfflineDictEntry("articulate", "স্পষ্টভাবে ব্যক্ত করা, সুবক্তা", "adjective", "Having the ability to speak fluently and coherently."),
        "audacious" to OfflineDictEntry("audacious", "দুঃসাহসী, নির্ভীক", "adjective", "Showing a willingness to take surprisingly bold risks."),
        "catalyst" to OfflineDictEntry("catalyst", "অনুঘটক, পরিবর্তনের চালিকাশক্তি", "noun", "A person or thing that precipitates an event or change."),
        "chronicle" to OfflineDictEntry("chronicle", "ইতিবৃত্ত, কালানুক্রমিক বিবরণ", "noun", "A factual written account of important or historical events."),
        "clandestine" to OfflineDictEntry("clandestine", "গোপন, গুপ্ত", "adjective", "Kept secret or done secretively."),
        "coherent" to OfflineDictEntry("coherent", "সঙ্গতিপূর্ণ, সুসংবদ্ধ", "adjective", "Logical and consistent."),
        "compelling" to OfflineDictEntry("compelling", "চিত্তাকর্ষক, অকাট্য", "adjective", "Evoking interest, attention, or admiration powerfully."),
        "conundrum" to OfflineDictEntry("conundrum", "জটিল সমস্যা, ধাঁধা", "noun", "A confusing and difficult problem or question."),
        "cryptic" to OfflineDictEntry("cryptic", "রহস্যময়, গুপ্ত অর্থপূর্ণ", "adjective", "Having a meaning that is mysterious or obscure."),
        "enigma" to OfflineDictEntry("enigma", "রহস্য, প্রহেলিকা", "noun", "A person or thing that is mysterious or puzzling."),
        "epiphany" to OfflineDictEntry("epiphany", "হঠাৎ উপলব্ধি, দিব্যজ্ঞান", "noun", "A moment of sudden and great revelation."),
        "equanimity" to OfflineDictEntry("equanimity", "মানসিক স্থিরতা, প্রশান্তি", "noun", "Mental calmness, composure, and evenness of temper."),
        "erudite" to OfflineDictEntry("erudite", "পণ্ডিত, বিদ্বান", "adjective", "Having or showing great knowledge or learning."),
        "esoteric" to OfflineDictEntry("esoteric", "গূঢ়, কেবল বিশেষজ্ঞদের বোধগম্য", "adjective", "Intended for only a small number of people with specialized knowledge."),
        "exacerbate" to OfflineDictEntry("exacerbate", "আরও খারাপ বা তীব্রতর করা", "verb", "Make a problem or negative feeling worse."),
        "formidable" to OfflineDictEntry("formidable", "দুর্দান্ত, শক্তিশালী", "adjective", "Inspiring fear or respect through being impressively powerful."),
        "foster" to OfflineDictEntry("foster", "লালন করা, উৎসাহিত করা", "verb", "Encourage or promote the development of something."),
        "futile" to OfflineDictEntry("futile", "ব্যর্থ, নিষ্ফল", "adjective", "Incapable of producing any useful result; pointless."),
        "horizon" to OfflineDictEntry("horizon", "দিগন্ত, দৃষ্টির সীমানা", "noun", "The line at which the earth's surface and the sky appear to meet."),
        "imperative" to OfflineDictEntry("imperative", "অপরিহার্য, জরুরি", "adjective", "Of vital importance; crucial."),
        "ineffable" to OfflineDictEntry("ineffable", "অবর্ণনীয়, ভাষাতীত", "adjective", "Too great or extreme to be expressed in words."),
        "insight" to OfflineDictEntry("insight", "অন্তর্দৃষ্টি, গভীর উপলব্ধি", "noun", "The capacity to gain an accurate and deep intuitive understanding."),
        "integrity" to OfflineDictEntry("integrity", "সততা, অখণ্ডতা", "noun", "The quality of being honest and having strong moral principles."),
        "intricate" to OfflineDictEntry("intricate", "জটিল, সূক্ষ্ম", "adjective", "Very complicated or detailed."),
        "intrinsic" to OfflineDictEntry("intrinsic", "অন্তর্নিহিত, মৌলিক", "adjective", "Belonging naturally; essential."),
        "labyrinth" to OfflineDictEntry("labyrinth", "গোলকধাঁধা", "noun", "A complicated irregular network of passages or paths."),
        "lament" to OfflineDictEntry("lament", "বিলাপ করা, শোক প্রকাশ করা", "verb", "A passionate expression of grief or sorrow."),
        "luminous" to OfflineDictEntry("luminous", "দীপ্তিময়, উজ্জ্বল", "adjective", "Full of or shedding light; bright or shining."),
        "melancholy" to OfflineDictEntry("melancholy", "বিষণ্ণতা, মনমরা ভাব", "noun", "A feeling of pensive sadness."),
        "mitigate" to OfflineDictEntry("mitigate", "প্রশমিত করা, কমানো", "verb", "Make less severe, serious, or painful."),
        "monsoon" to OfflineDictEntry("monsoon", "বর্ষাকাল, মৌসুমি বায়ু", "noun", "A seasonal prevailing wind in South Asia bringing heavy rain."),
        "noor" to OfflineDictEntry("noor", "আলো, জ্যোতি, নূর", "noun", "Light, radiance, or cherished illumination (Arabic/Persian literary loanword)."),
        "nuance" to OfflineDictEntry("nuance", "সূক্ষ্ম পার্থক্য বা ভাব", "noun", "A subtle difference in or shade of meaning or expression."),
        "obsolete" to OfflineDictEntry("obsolete", "অপ্রচলিত, সেকেলে", "adjective", "No longer produced or used; out of date."),
        "pervasive" to OfflineDictEntry("pervasive", "সর্বব্যাপী, পরিব্যাপ্ত", "adjective", "Spreading widely throughout an area or group."),
        "poignant" to OfflineDictEntry("poignant", "মর্মস্পর্শী, করুণ", "adjective", "Evoking a keen sense of sadness or regret."),
        "precarious" to OfflineDictEntry("precarious", "অনিশ্চিত, বিপজ্জনক", "adjective", "Not securely held; dangerously likely to collapse."),
        "profound" to OfflineDictEntry("profound", "গভীর, প্রগাঢ়", "adjective", "Very great or intense; showing deep insight."),
        "relentless" to OfflineDictEntry("relentless", "অবিরাম, নিরলস, নিষ্ঠুর", "adjective", "Oppressively constant; incessant."),
        "rhetoric" to OfflineDictEntry("rhetoric", "অলঙ্কারশাস্ত্র, বাগ্মিতা", "noun", "The art of effective or persuasive speaking or writing."),
        "sagacious" to OfflineDictEntry("sagacious", "বিচক্ষণ, জ্ঞানী", "adjective", "Having or showing keen mental discernment and good judgment."),
        "sanctuary" to OfflineDictEntry("sanctuary", "আশ্রয়স্থল, নিরাপদ স্থান", "noun", "A place of refuge or safety."),
        "scrutinize" to OfflineDictEntry("scrutinize", "খুঁটিয়ে পরীক্ষা করা", "verb", "Examine or inspect closely and thoroughly."),
        "solitude" to OfflineDictEntry("solitude", "নির্জনতা, একাকীত্ব", "noun", "The state or situation of being alone."),
        "stoic" to OfflineDictEntry("stoic", "নির্বিকার, সুখ-দুঃখে অবিচল", "adjective", "Enduring pain and hardship without showing feelings or complaining."),
        "taciturn" to OfflineDictEntry("taciturn", "স্বল্পভাষী, মিতভাষী", "adjective", "Reserved or uncommunicative in speech."),
        "transient" to OfflineDictEntry("transient", "ক্ষণস্থায়ী, অস্থায়ী", "adjective", "Lasting only for a short time; impermanent."),
        "trepidation" to OfflineDictEntry("trepidation", "ভয়, কম্পন, আতঙ্ক", "noun", "A feeling of fear or agitation about something that may happen."),
        "unwavering" to OfflineDictEntry("unwavering", "অবিচল, দৃঢ়", "adjective", "Steady or resolute; not wavering."),
        // Everyday high-frequency English reading vocabulary
        "to" to OfflineDictEntry("to", "প্রতি, দিকে, কাছে, উদ্দেশ্যে", "preposition", "Expressing direction, destination, recipient, or purpose."),
        "this" to OfflineDictEntry("this", "এই, এটি, এ", "pronoun / determiner", "Identifying a specific person or thing close at hand or just mentioned."),
        "that" to OfflineDictEntry("that", "সেই, ওটি, যে", "pronoun / determiner", "Identifying a specific person or thing observed or previously mentioned."),
        "the" to OfflineDictEntry("the", "টি, টা, খানা (নির্দিষ্ট)", "article", "Definite article referring to a specific noun."),
        "and" to OfflineDictEntry("and", "এবং, ও, আর", "conjunction", "Used to connect words, clauses, or sentences."),
        "of" to OfflineDictEntry("of", "এর, র, সম্পর্কে", "preposition", "Expressing relationship, belonging, or origin."),
        "in" to OfflineDictEntry("in", "ভিতরে, মধ্যে, এ", "preposition", "Expressing inclusion, location, or time."),
        "for" to OfflineDictEntry("for", "জন্য, কারণে, পক্ষে", "preposition", "Indicating purpose, recipient, or duration."),
        "with" to OfflineDictEntry("with", "সাথে, সঙ্গে, দিয়ে", "preposition", "Accompanied by or using."),
        "from" to OfflineDictEntry("from", "থেকে, হতে", "preposition", "Indicating the starting point or origin."),
        "both" to OfflineDictEntry("both", "উভয়, দুজনই, দুটিই", "determiner", "Used to refer to two people or things together."),
        "book" to OfflineDictEntry("book", "বই, গ্রন্থ, পুস্তক", "noun", "A written or printed literary work."),
        "dedicated" to OfflineDictEntry("dedicated", "উৎসর্গীকৃত, নিবেদিতপ্রাণ", "adjective / verb", "Devoted to a task, person, or purpose; inscribed in honor of someone."),
        "eye" to OfflineDictEntry("eye", "চোখ, নয়ন, চক্ষু", "noun", "The organ of sight; also used poetically for someone cherished."),
        "eyes" to OfflineDictEntry("eyes", "চোখ, নয়নযুগল, দৃষ্টি", "noun", "Plural of eye; sight or gaze."),
        "woman" to OfflineDictEntry("woman", "নারী, মহিলা, স্ত্রীলোক", "noun", "An adult female human being."),
        "women" to OfflineDictEntry("women", "নারীসমাজ, মহিলারা, নারীরা", "noun", "Plural of woman."),
        "my" to OfflineDictEntry("my", "আমার", "determiner", "Belonging to or associated with the speaker."),
        "her" to OfflineDictEntry("her", "তার, তাকে", "pronoun", "Belonging to or referring to a female person."),
        "his" to OfflineDictEntry("his", "তার", "determiner", "Belonging to or referring to a male person."),
        "she" to OfflineDictEntry("she", "সে, তিনি (স্ত্রী)", "pronoun", "Used to refer to a female person."),
        "he" to OfflineDictEntry("he", "সে, তিনি (পুং)", "pronoun", "Used to refer to a male person."),
        "said" to OfflineDictEntry("said", "বলল, বললেন, বলেছিলেন", "verb", "Past tense of say; uttered words."),
        "refused" to OfflineDictEntry("refused", "অস্বীকার করেছিল, প্রত্যাখ্যান করেছিল", "verb", "Indicated unwillingness to accept or do something."),
        "live" to OfflineDictEntry("live", "বাস করা, বেঁচে থাকা, জীবনযাপন করা", "verb", "Remain alive or make one's home in a particular place."),
        "weed" to OfflineDictEntry("weed", "আগাছা", "noun", "A wild plant growing where it is not wanted."),
        "frowned" to OfflineDictEntry("frowned", "ভ্রু কুঁচকালো, বিরক্তি প্রকাশ করল", "verb", "Furrowed one's brow in displeasure, worry, or concentration."),
        "suppress" to OfflineDictEntry("suppress", "দমন করা, চেপে রাখা", "verb", "Forcibly put an end to or restrain a feeling or action."),
        "protest" to OfflineDictEntry("protest", "প্রতিবাদ, আপত্তি", "noun / verb", "A statement or action expressing disapproval or objection."),
        "remember" to OfflineDictEntry("remember", "মনে রাখা, স্মরণ করা", "verb", "Have in or be able to bring to one's mind an awareness of someone or something."),
        "heard" to OfflineDictEntry("heard", "শুনেছিল, শুনেছিলেন", "verb", "Past tense of hear; perceived with the ear."),
        "word" to OfflineDictEntry("word", "শব্দ, কথা, বাণী", "noun", "A single distinct meaningful element of speech or writing."),
        "father" to OfflineDictEntry("father", "বাবা, পিতা", "noun", "A male parent."),
        "mother" to OfflineDictEntry("mother", "মা, মাতা, জননী", "noun", "A female parent."),
        "house" to OfflineDictEntry("house", "বাড়ি, গৃহ, ঘর", "noun", "A building for human habitation."),
        "village" to OfflineDictEntry("village", "গ্রাম, পল্লী", "noun", "A small community or group of houses in a rural area."),
        "family" to OfflineDictEntry("family", "পরিবার, পরিজন", "noun", "A group consisting of parents and children or relatives."),
        "time" to OfflineDictEntry("time", "সময়, কাল, বার", "noun", "The indefinite continued progress of existence and events."),
        "years" to OfflineDictEntry("years", "বছর, বর্ষ", "noun", "Plural of year."),
        "first" to OfflineDictEntry("first", "প্রথম, প্রারম্ভিক", "adjective", "Coming before all others in time or order."),
        "old" to OfflineDictEntry("old", "পুরোনো, বৃদ্ধ, বয়সী", "adjective", "Having lived for a long time; aged."),
        "love" to OfflineDictEntry("love", "ভালোবাসা, প্রেম, স্নেহ", "noun / verb", "An intense feeling of deep affection."),
        "heart" to OfflineDictEntry("heart", "হৃদয়, মন, অন্তর", "noun", "The center of emotion and affection."),
        "light" to OfflineDictEntry("light", "আলো, জ্যোতি, হালকা", "noun / adjective", "Natural illumination; also not heavy."),
        "silence" to OfflineDictEntry("silence", "নীরবতা, নিস্তব্ধতা", "noun", "Complete absence of sound."),
        "memory" to OfflineDictEntry("memory", "স্মৃতি, স্মরণশক্তি", "noun", "The faculty by which the mind stores and remembers information."),
        "journey" to OfflineDictEntry("journey", "যাত্রা, ভ্রমণ, পথচলা", "noun", "An act of traveling from one place to another."),
        "courage" to OfflineDictEntry("courage", "সাহস, বীরত্ব, মনোবল", "noun", "The ability to do something that frightens one; bravery."),
        "sorrow" to OfflineDictEntry("sorrow", "দুঃখ, বেদনা, শোক", "noun", "A feeling of deep distress caused by loss or disappointment."),
        "hope" to OfflineDictEntry("hope", "আশা, প্রত্যাশা", "noun / verb", "A feeling of expectation and desire for a certain thing to happen."),
        "shadow" to OfflineDictEntry("shadow", "ছায়া, আঁধার", "noun", "A dark area or shape produced by a body coming between rays of light and a surface."),
        // Expanded V13 offline literature & academic core
        "wisdom" to OfflineDictEntry("wisdom", "প্রজ্ঞা, জ্ঞান, বিচক্ষণতা", "noun", "The quality of having experience, knowledge, and good judgment."),
        "destiny" to OfflineDictEntry("destiny", "ভাগ্য, নিয়তি, ভবিতব্য", "noun", "The events that will necessarily happen to a particular person in the future."),
        "freedom" to OfflineDictEntry("freedom", "স্বাধীনতা, মুক্তি", "noun", "The power or right to act, speak, or think without hindrance."),
        "truth" to OfflineDictEntry("truth", "সত্য, বাস্তবতা", "noun", "The quality or state of being in accordance with fact or reality."),
        "knowledge" to OfflineDictEntry("knowledge", "জ্ঞান, বিদ্যা, অবগতি", "noun", "Facts, information, and skills acquired through experience or education."),
        "history" to OfflineDictEntry("history", "ইতিহাস, অতীত বৃত্তান্ত", "noun", "The study of past events, particularly in human affairs."),
        "dream" to OfflineDictEntry("dream", "স্বপ্ন, কল্পনা", "noun / verb", "A cherished aspiration, ambition, or series of thoughts during sleep."),
        "river" to OfflineDictEntry("river", "নদী, তটিনী", "noun", "A large natural stream of water flowing in a channel to the sea or a lake."),
        "rain" to OfflineDictEntry("rain", "বৃষ্টি, বারিধারা", "noun / verb", "Moisture condensed from the atmosphere that falls visibly in separate drops."),
        "sky" to OfflineDictEntry("sky", "আকাশ, গগন, নভঃ", "noun", "The region of the atmosphere and outer space seen from the earth."),
        "earth" to OfflineDictEntry("earth", "পৃথিবী, মাটি, ধরণী", "noun", "The planet on which we live; soil or ground."),
        "peace" to OfflineDictEntry("peace", "শান্তি, প্রশান্তি", "noun", "Freedom from disturbance; tranquility."),
        "voice" to OfflineDictEntry("voice", "কণ্ঠস্বর, আওয়াজ, মতামত", "noun", "The sound produced in a person's larynx and uttered through the mouth."),
        "story" to OfflineDictEntry("story", "গল্প, কাহিনি, আখ্যান", "noun", "An account of imaginary or real people and events told for entertainment."),
        "chapter" to OfflineDictEntry("chapter", "অধ্যায়, পরিচ্ছেদ", "noun", "A main division of a book."),
        "page" to OfflineDictEntry("page", "পৃষ্ঠা, পাতা", "noun", "One side of a sheet of paper in a book or periodical."),
        "language" to OfflineDictEntry("language", "ভাষা, বুলি", "noun", "The principal method of human communication consisting of structured words."),
        "meaning" to OfflineDictEntry("meaning", "অর্থ, মানে, তাৎপর্য", "noun", "What is meant by a word, text, concept, or action."),
        "patience" to OfflineDictEntry("patience", "ধৈর্য, সহিষ্ণুতা", "noun", "The capacity to accept or tolerate delay, trouble, or suffering calmly."),
        "curiosity" to OfflineDictEntry("curiosity", "কৌতূহল, জানার আগ্রহ", "noun", "A strong desire to know or learn something."),
        "compassion" to OfflineDictEntry("compassion", "করুণা, মমতা, সহানুভূতি", "noun", "Sympathetic pity and concern for the sufferings or misfortunes of others."),
        "dignity" to OfflineDictEntry("dignity", "মর্যাদা, আত্মসম্মান, গাম্ভীর্য", "noun", "The state or quality of being worthy of honor or respect."),
        "sacrifice" to OfflineDictEntry("sacrifice", "ত্যাগ, উৎসর্গ", "noun / verb", "An act of giving up something valued for the sake of something else."),
        "devotion" to OfflineDictEntry("devotion", "ভক্তি, নিষ্ঠা, একাগ্রতা", "noun", "Love, loyalty, or enthusiasm for a person, activity, or cause."),
        "whisper" to OfflineDictEntry("whisper", "ফিসফিস করা, মৃদু স্বর", "verb / noun", "Speak very softly using one's breath rather than one's throat."),
        "twilight" to OfflineDictEntry("twilight", "গোধূলি, সন্ধ্যালোক", "noun", "The soft glowing light from the sky when the sun is below the horizon."),
        "dawn" to OfflineDictEntry("dawn", "ভোর, উষা, সূচনা", "noun", "The first appearance of light in the sky before sunrise."),
        "dusk" to OfflineDictEntry("dusk", "সন্ধ্যা, গোধূলিবেলা", "noun", "The darker stage of twilight."),
        "horizon" to OfflineDictEntry("horizon", "দিগন্ত, দৃষ্টির সীমানা", "noun", "The line at which the earth's surface and the sky appear to meet."),
        "wander" to OfflineDictEntry("wander", "ঘুরে বেড়ানো, বিচরণ করা", "verb", "Walk or move in a leisurely, casual, or aimless way."),
        "yearn" to OfflineDictEntry("yearn", "ব্যাকুল হওয়া, আকুল আকাঙ্ক্ষা করা", "verb", "Have an intense feeling of longing for something."),
        "endure" to OfflineDictEntry("endure", "সহ্য করা, টিকে থাকা", "verb", "Suffer something painful or difficult patiently; remain in existence.")
    )

    val b2e: Map<String, OfflineDictEntry> = mapOf(
        "ক্ষণস্থায়ী" to OfflineDictEntry("ক্ষণস্থায়ী", "ephemeral, transient", "adjective", "Lasting for only a brief period of time."),
        "নূর" to OfflineDictEntry("নূর", "radiance, light", "noun", "Luminous light or cherished illumination."),
        "বর্ষা" to OfflineDictEntry("বর্ষা", "monsoon, rainy season", "noun", "The seasonal monsoon rains in South Asia."),
        "সহনশীলতা" to OfflineDictEntry("সহনশীলতা", "resilience, endurance", "noun", "Capacity to recover and endure through hardship."),
        "প্রশান্তি" to OfflineDictEntry("প্রশান্তি", "equanimity, serenity", "noun", "Deep mental calmness and peace."),
        "অন্তর্দৃষ্টি" to OfflineDictEntry("অন্তর্দৃষ্টি", "insight, deep perception", "noun", "Accurate and deep intuitive understanding."),
        "সাহিত্য" to OfflineDictEntry("সাহিত্য", "literature", "noun", "Written works of artistic and intellectual value."),
        "অনুবাদ" to OfflineDictEntry("অনুবাদ", "translation", "noun", "Rendering of text from one language into another."),
        "স্মৃতিকাতরতা" to OfflineDictEntry("স্মৃতিকাতরতা", "nostalgia", "noun", "Sentimental longing for the past."),
        "বিচক্ষণ" to OfflineDictEntry("বিচক্ষণ", "sagacious, discerning", "adjective", "Showing keen judgment and wisdom."),
        "ভালোবাসা" to OfflineDictEntry("ভালোবাসা", "love, affection", "noun", "Deep affection and care."),
        "স্বাধীনতা" to OfflineDictEntry("স্বাধীনতা", "freedom, liberty", "noun", "The state of being free and independent."),
        "প্রজ্ঞা" to OfflineDictEntry("প্রজ্ঞা", "wisdom, deep insight", "noun", "Profound knowledge and wise judgment."),
        "গোধূলি" to OfflineDictEntry("গোধূলি", "twilight, dusk", "noun", "Soft evening light after sunset."),
        "আকাশ" to OfflineDictEntry("আকাশ", "sky, heavens", "noun", "The expanse above the earth."),
        "নদী" to OfflineDictEntry("নদী", "river", "noun", "A large flowing stream of water."),
        "ধৈর্য" to OfflineDictEntry("ধৈর্য", "patience, perseverance", "noun", "Calm endurance through difficulty or waiting."),
        "কৌতূহল" to OfflineDictEntry("কৌতূহল", "curiosity", "noun", "Eager desire to learn or know."),
        "সাহস" to OfflineDictEntry("সাহস", "courage, bravery", "noun", "Strength in the face of fear or adversity."),
        "আশা" to OfflineDictEntry("আশা", "hope, expectation", "noun", "Optimistic expectation for the future.")
    )

    private val irregularLemmas: Map<String, String> = mapOf(
        "went" to "go", "gone" to "go",
        "saw" to "see", "seen" to "see",
        "thought" to "think",
        "knew" to "know", "known" to "know",
        "felt" to "feel",
        "told" to "tell",
        "found" to "find",
        "spoke" to "speak", "spoken" to "speak",
        "wrote" to "write", "written" to "write",
        "began" to "begin", "begun" to "begin",
        "broke" to "break", "broken" to "break",
        "chose" to "choose", "chosen" to "choose",
        "fell" to "fall", "fallen" to "fall",
        "forgave" to "forgive",
        "gave" to "give", "given" to "give",
        "grew" to "grow", "grown" to "grow",
        "held" to "hold",
        "kept" to "keep",
        "left" to "leave",
        "lost" to "lose",
        "made" to "make",
        "meant" to "mean",
        "met" to "meet",
        "paid" to "pay",
        "ran" to "run",
        "sat" to "sit",
        "slept" to "sleep",
        "spent" to "spend",
        "stood" to "stand",
        "took" to "take", "taken" to "take",
        "taught" to "teach",
        "understood" to "understand",
        "wept" to "weep",
        "children" to "child",
        "men" to "man",
        "feet" to "foot",
        "teeth" to "tooth",
        "lives" to "life",
        "leaves" to "leaf",
        "wolves" to "wolf",
        "knives" to "knife"
    )

    internal fun generateEnglishLemmaCandidates(lowerWord: String): List<String> {
        val w = lowerWord.trim().lowercase()
        if (w.length < 3) return emptyList()
        val out = linkedSetOf<String>()

        irregularLemmas[w]?.let { out.add(it) }

        if (w.length > 4 && w.endsWith("ies")) {
            out.add(w.dropLast(3) + "y")
        }
        if (w.length > 4 && w.endsWith("ves")) {
            out.add(w.dropLast(3) + "f")
            out.add(w.dropLast(3) + "fe")
        }
        if (w.length > 4 && w.endsWith("es")) {
            out.add(w.dropLast(2))
        }
        if (w.length > 3 && w.endsWith("s") &&
            !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")
        ) {
            out.add(w.dropLast(1))
        }
        if (w.length > 4 && w.endsWith("ied")) {
            out.add(w.dropLast(3) + "y")
        }
        if (w.length > 5 && w.endsWith("ing")) {
            val stem = w.dropLast(3)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2] &&
                stem.last() !in "aeiou"
            ) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(stem + "e")
        }
        if (w.length > 4 && w.endsWith("ed")) {
            val stem = w.dropLast(2)
            if (stem.length >= 3 && stem.last() == stem[stem.length - 2] &&
                stem.last() !in "aeiou"
            ) {
                out.add(stem.dropLast(1))
            }
            out.add(stem)
            out.add(w.dropLast(1))
        }
        if (w.length > 5 && w.endsWith("ily")) {
            out.add(w.dropLast(3) + "y")
        } else if (w.length > 5 && w.endsWith("ly")) {
            out.add(w.dropLast(2))
            out.add(w.dropLast(2) + "e")
        }
        if (w.length > 4 && w.endsWith("ier")) {
            out.add(w.dropLast(3) + "y")
        }
        if (w.length > 5 && w.endsWith("iest")) {
            out.add(w.dropLast(4) + "y")
        }
        if (w.length > 4 && w.endsWith("er")) {
            out.add(w.dropLast(2))
            out.add(w.dropLast(1))
        }
        if (w.length > 5 && w.endsWith("est")) {
            out.add(w.dropLast(3))
            out.add(w.dropLast(2))
        }
        if (w.length > 6 && w.endsWith("ness")) {
            out.add(w.dropLast(4))
        }

        return out.filter { it.length >= 2 && it != w }
    }

    fun totalOfflineEntries(): Int = e2b.size + b2e.size

    fun lookup(word: String, sourceLang: String, targetLang: String): OfflineDictEntry? {
        val raw = word.trim()
            .trim('"', '\'', '“', '”', '‘', '’', '.', ',', ';', ':', '!', '?', '(', ')', '[', ']', '—', '-', '।')
        if (raw.isEmpty()) return null
        val cSrc = LanguageRegistry.canonicalize(sourceLang)
        val cTgt = LanguageRegistry.canonicalize(targetLang)
        if ((cSrc in setOf("en", "auto", "und")) && cTgt == "bn") {
            val lower = raw.lowercase()
            e2b[lower]?.let { return it }
            for (lemma in generateEnglishLemmaCandidates(lower)) {
                e2b[lemma]?.let { return it }
            }
        }
        if ((cSrc in setOf("bn", "auto", "und")) && cTgt == "en") {
            return b2e[raw]
        }
        return null
    }

    /**
     * Checks active Android network connectivity cleanly without making external requests.
     */
    fun isInternetAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    const val INTERNET_REQUIRED_MESSAGE =
        "Internet Required — অফলাইন ডিকশনারিতে শব্দটি নেই; AI অনুবাদের জন্য ইন্টারনেট সংযোগ প্রয়োজন।"
}
