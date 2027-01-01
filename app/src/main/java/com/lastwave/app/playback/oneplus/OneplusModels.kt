package com.lastwave.app.playback.oneplus

/**
 * OnePlus / OPPO earbuds models for the HeyMelody-protocol client in this package.
 *
 * Catalog facts (product ids, Bluetooth names, noise-mode indices, EQ preset indices/names,
 * game-mode support) transcribed from HeyMelody's bundled device catalog as published by the
 * PairFree project (GPL-3.0, data/oneplus/devices.json). Hidden entries are regional variants:
 * they share names with visible ones, so [OneplusModels.byId] prefers a visible model and
 * [OneplusModels.fromName] prefers the longest matching name.
 */
data class OneplusNoiseChild(val index: Int, val type: String)

data class OneplusNoiseMode(
    val index: Int,
    val type: String,
    val children: List<OneplusNoiseChild> = emptyList(),
)

data class OneplusPreset(val index: Int, val name: String)

data class OneplusModel(
    val id: String,
    val name: String,
    val names: List<String>,
    val brand: String,
    val hidden: Boolean,
    val noise: List<OneplusNoiseMode>,
    val presets: List<OneplusPreset>,
    val gameMode: Boolean,
)

/** UI-level noise kinds. Buds-side types (smart/strong/moderate/light) fold into [ANC]. */
enum class OneplusNoiseKind { OFF, ANC, AUTO, TRANSPARENCY }

fun OneplusModel.flatNoiseTypes(): List<Pair<Int, String>> =
    noise.flatMap { mode -> listOf(mode.index to mode.type) + mode.children.map { it.index to it.type } }

fun kindOfType(type: String): OneplusNoiseKind? = when (type) {
    "off" -> OneplusNoiseKind.OFF
    "noise_cancelling", "smart", "strong", "moderate", "light" -> OneplusNoiseKind.ANC
    "auto" -> OneplusNoiseKind.AUTO
    "transparency", "voice_focus" -> OneplusNoiseKind.TRANSPARENCY
    else -> null
}

fun OneplusModel.typeForIndex(index: Int?): String? =
    flatNoiseTypes().firstOrNull { it.first == index }?.second

fun OneplusModel.kindForIndex(index: Int?): OneplusNoiseKind? =
    typeForIndex(index)?.let { kindOfType(it) }

/** The buds-side mode index to write for a UI kind: ANC prefers the plain noise_cancelling mode, then its strengths. */
fun OneplusModel.indexForKind(kind: OneplusNoiseKind): Int? {
    val flat = flatNoiseTypes()
    fun firstOf(vararg types: String): Int? =
        types.firstNotNullOfOrNull { type -> flat.firstOrNull { it.second == type }?.first }
    return when (kind) {
        OneplusNoiseKind.OFF -> firstOf("off")
        OneplusNoiseKind.TRANSPARENCY -> firstOf("transparency", "voice_focus")
        OneplusNoiseKind.AUTO -> firstOf("auto")
        OneplusNoiseKind.ANC -> firstOf("noise_cancelling", "smart", "strong", "moderate", "light")
    }
}

/** Strength choices shown under ANC: a noise_cancelling mode's children, or the top-level strength modes of older models. */
fun OneplusModel.ancStrengthOptions(): List<Pair<Int, String>> {
    noise.firstOrNull { it.type == "noise_cancelling" && it.children.isNotEmpty() }
        ?.let { return it.children.map { child -> child.index to child.type } }
    return noise.filter { it.type in setOf("smart", "strong", "moderate", "light") }
        .map { it.index to it.type }
}

fun OneplusModel.kinds(): List<OneplusNoiseKind> =
    OneplusNoiseKind.values().filter { indexForKind(it) != null }

object OneplusModels {
    val ALL: List<OneplusModel> = listOf(
    OneplusModel("050410","OPPO Enco M31",listOf("OPPO Enco M31"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("050C10","OPPO Enco M33",listOf("OPPO Enco M33"),"OPPO",true,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bold"),OneplusPreset(3,"Clear vocals"),OneplusPreset(1,"Bass boost")),false),
    OneplusModel("050C14","OnePlus BulletsWireless Z2 ANC",listOf("OnePlus BulletsWireless Z2 ANC"),"OnePlus",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bold"),OneplusPreset(3,"Clear Vocals"),OneplusPreset(1,"Bass")),false),
    OneplusModel("051014","OnePlus Bullets Wireless Z3",listOf("OnePlus Bullets Wireless Z3"),"OnePlus",false,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Clear Vocals"),OneplusPreset(1,"Bass"),OneplusPreset(2,"Bold")),false),
    OneplusModel("060410","OPPO Enco Free",listOf("OPPO Enco Free"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("060414","OnePlus Buds",listOf("OnePlus Buds"),"OnePlus",false,listOf(),listOf(),false),
    OneplusModel("060810","OPPO Enco W31",listOf("OPPO Enco W31"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("060814","OnePlus Buds Z",listOf("OnePlus Buds Z"),"OnePlus",false,listOf(),listOf(),false),
    OneplusModel("060C10","OPPO Enco W51",listOf("OPPO Enco W51"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("060C14","OnePlus Buds Pro",listOf("OnePlus Buds Pro"),"OnePlus",false,listOf(OneplusNoiseMode(4,"smart",listOf()),OneplusNoiseMode(3,"strong",listOf()),OneplusNoiseMode(2,"light",listOf()),OneplusNoiseMode(0,"off",listOf()),OneplusNoiseMode(1,"transparency",listOf())),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),false),
    OneplusModel("061014","OnePlus Buds Z2",listOf("OnePlus Buds Z2"),"OnePlus",false,listOf(OneplusNoiseMode(3,"strong",listOf()),OneplusNoiseMode(2,"light",listOf()),OneplusNoiseMode(0,"off",listOf()),OneplusNoiseMode(1,"transparency",listOf())),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),false),
    OneplusModel("061410","OPPO Enco X",listOf("OPPO Enco X"),"OPPO",false,listOf(OneplusNoiseMode(3,"strong",listOf()),OneplusNoiseMode(2,"light",listOf()),OneplusNoiseMode(0,"off",listOf()),OneplusNoiseMode(1,"transparency",listOf())),listOf(OneplusPreset(0,"Default"),OneplusPreset(1,"Dynaudio Simple & Clear"),OneplusPreset(2,"Dynaudio Warm & Soft")),false),
    OneplusModel("061414","OnePlus Nord Buds",listOf("OnePlus Nord Buds"),"OnePlus",false,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),false),
    OneplusModel("061810","OPPO Enco Air",listOf("OPPO Enco Air"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("061814","OnePlus Buds N",listOf("OnePlus Buds N"),"OnePlus",true,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),false),
    OneplusModel("061C10","OPPO Enco Play",listOf("OPPO Enco Play"),"OPPO",false,listOf(),listOf(),false),
    OneplusModel("061C14","OnePlus Nord Buds CE",listOf("OnePlus Nord Buds CE"),"OnePlus",false,listOf(),listOf(OneplusPreset(1,"Bass"),OneplusPreset(0,"Balanced"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(3,"Gentle")),true),
    OneplusModel("062010","OPPO Enco Free2",listOf("OPPO Enco Free2"),"OPPO",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf()),OneplusNoiseMode(3,"voice_focus",listOf())),listOf(OneplusPreset(0,"Classic"),OneplusPreset(1,"Dynamic bass"),OneplusPreset(2,"Clear vocals"),OneplusPreset(3,"Clear")),true),
    OneplusModel("062014","OnePlus Buds Pro 2",listOf("OnePlus Buds Pro 2"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("062410","OPPO Enco Buds",listOf("OPPO Enco Buds"),"OPPO",false,listOf(),listOf(),true),
    OneplusModel("062414","OnePlus Nord Buds 2",listOf("OnePlus Nord Buds 2"),"OnePlus",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bold"),OneplusPreset(3,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("062810","OPPO Enco Air Lite",listOf("OPPO Enco Air Lite"),"OPPO",false,listOf(),listOf(),true),
    OneplusModel("062814","OnePlus Buds Ace",listOf("OnePlus Buds Ace"),"OnePlus",true,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bold"),OneplusPreset(1,"Bass")),true),
    OneplusModel("062C14","OnePlus Nord Buds 2r",listOf("OnePlus Nord Buds 2r"),"OnePlus",false,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bass"),OneplusPreset(1,"Bold")),true),
    OneplusModel("063010","OPPO Enco R",listOf("OPPO Enco R"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals"),OneplusPreset(3,"Gentle")),true),
    OneplusModel("063014","OnePlus Buds Pro 2（轻享版）",listOf("OnePlus Buds Pro 2（轻享版）"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("063410","OPPO Enco Air2",listOf("OPPO Enco Air2"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("063414","OnePlus Buds Pro 2R",listOf("OnePlus Buds Pro 2R"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("063810","OPPO Enco Air2 Pro",listOf("OPPO Enco Air2 Pro"),"OPPO",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf()),OneplusNoiseMode(3,"voice_focus",listOf())),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("063C10","OPPO Enco X2",listOf("OPPO Enco X2"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"),OneplusNoiseChild(9,"voice_focus")))),listOf(OneplusPreset(0,"Dynaudio Real"),OneplusPreset(1,"Dynaudio Simple & Clear"),OneplusPreset(2,"Dynaudio Punchy")),true),
    OneplusModel("063C14","OnePlus Buds 3",listOf("OnePlus Buds 3"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("064010","OPPO Enco Free2i",listOf("OPPO Enco Free2i"),"OPPO",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf()),OneplusNoiseMode(3,"voice_focus",listOf())),listOf(OneplusPreset(0,"Classic"),OneplusPreset(1,"Dynamic bass"),OneplusPreset(2,"Clear vocals"),OneplusPreset(3,"Clear")),true),
    OneplusModel("064014","OnePlus Buds Pro 3",listOf("OnePlus Buds Pro 3"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(1,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(3,"Bass"),OneplusPreset(7,"Dynaudio featured")),true),
    OneplusModel("064410","OPPO Enco Air2i",listOf("OPPO Enco Air2i"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("064414","OnePlus Nord Buds 3 Pro",listOf("OnePlus Nord Buds 3 Pro"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(3,"Balanced (Default)"),OneplusPreset(4,"Clear Vocals"),OneplusPreset(5,"Bass")),true),
    OneplusModel("064810","OPPO Enco Buds2",listOf("OPPO Enco Buds2"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("064814","OnePlus Buds V",listOf("OnePlus Buds V"),"OnePlus",true,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bass"),OneplusPreset(1,"Bold")),true),
    OneplusModel("064C10","OPPO Enco Air3",listOf("OPPO Enco Air3"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("064C14","OnePlus Buds Ace 2",listOf("OnePlus Buds Ace 2"),"OnePlus",true,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(3,"Balanced (Default)"),OneplusPreset(4,"Clear Vocals"),OneplusPreset(5,"Bass")),true),
    OneplusModel("065010","OPPO Enco R Pro",listOf("OPPO Enco R Pro"),"OPPO",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf()),OneplusNoiseMode(3,"voice_focus",listOf())),listOf(OneplusPreset(0,"Reno Featured (Dawn)"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("065014","OnePlus Nord Buds 3",listOf("OnePlus Nord Buds 3"),"OnePlus",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(3,"Balanced (Default)"),OneplusPreset(4,"Clear Vocals"),OneplusPreset(5,"Bass")),true),
    OneplusModel("065414","OnePlus Buds 4",listOf("OnePlus Buds 4"),"OnePlus",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"),OneplusNoiseChild(7,"smart"))),OneplusNoiseMode(11,"auto",listOf()),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(1,"Clear Vocals"),OneplusPreset(2,"Bass")),true),
    OneplusModel("065810","OPPO Enco R2",listOf("OPPO Enco R2"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Reno Featured (Sunrise Glow)"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("065854","OnePlus Nord Buds 3r",listOf("OnePlus Nord Buds 3r"),"OnePlus",false,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("065C10","OPPO Enco Air3 Pro",listOf("OPPO Enco Air3 Pro"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Natural Inspiration")),true),
    OneplusModel("066010","OPPO Enco Free3",listOf("OPPO Enco Free3"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Natural Inspiration")),true),
    OneplusModel("066054","OnePlus Buds 3V",listOf("OnePlus Buds 3V","OnePlus Nord Curie DO"),"OnePlus",true,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("066414","OnePlus Buds Ace 3",listOf("OnePlus Buds Ace 3","OnePlus Nord Buds Einstein 1"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("066810","OPPO Enco X3i",listOf("OPPO Enco X3i"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("066814","OnePlus Nord Buds 4 Pro",listOf("OnePlus Nord Buds 4 Pro","OnePlus Nord Buds Einstein 2"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("066C10","OPPO Enco Air2（新声版）",listOf("OPPO Enco Air2（新声版）"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("067010","OPPO Enco Air3i",listOf("OPPO Enco Air3i"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("067014","OnePlus Nord Buds 4",listOf("OnePlus Nord Buds 4","OnePlus Nord Buds ohm EX"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(1,"Clear Vocals"),OneplusPreset(2,"Bass")),true),
    OneplusModel("067410","OPPO Enco X3",listOf("OPPO Enco X3"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"),OneplusNoiseChild(9,"voice_focus")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(1,"HD clarity"),OneplusPreset(2,"Pure vocals"),OneplusPreset(3,"Thundering bass"),OneplusPreset(7,"Dynaudio featured")),true),
    OneplusModel("067414","OnePlus Flow Buds",listOf("OnePlus Flow Buds","OnePlus Nord Buds Laplace 4"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(1,"Bass")),true),
    OneplusModel("067810","OPPO Enco Air3s",listOf("OPPO Enco Air3s"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("067814","OnePlus Buds Pro 4",listOf("OnePlus Buds Pro 4","OnePlus Buds Bohr"),"OnePlus",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(11,"auto",listOf(OneplusNoiseChild(12,"less_noise"),OneplusNoiseChild(13,"standard_noise"),OneplusNoiseChild(14,"more_noise"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(1,"Bold"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(3,"Bass"),OneplusPreset(7,"Dynaudio featured")),true),
    OneplusModel("067C10","OPPO Enco Air4 Pro",listOf("OPPO Enco Air4 Pro"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("068010","OPPO Enco Buds2 Pro",listOf("OPPO Enco Buds2 Pro"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(2,"Bass"),OneplusPreset(1,"Bold")),true),
    OneplusModel("068410","OPPO Enco R3",listOf("OPPO Enco R3"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Reno Featured (Purple Galaxy)"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("068414","OnePlus Buds",listOf("OnePlus Buds"),"OnePlus",false,listOf(),listOf(),false),
    OneplusModel("068810","OPPO Enco Air 3i",listOf("OPPO Enco Air 3i"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("068814","OnePlus Buds Z",listOf("OnePlus Buds Z"),"OnePlus",false,listOf(),listOf(),false),
    OneplusModel("068C10","OPPO Enco Free4",listOf("OPPO Enco Free4"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"),OneplusNoiseChild(7,"smart"))),OneplusNoiseMode(11,"auto",listOf()),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(1,"Pure vocals"),OneplusPreset(2,"Thundering bass")),true),
    OneplusModel("069010","OPPO Enco Air4",listOf("OPPO Enco Air4"),"OPPO",false,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("069850","OPPO Enco Air4i",listOf("OPPO Enco Air4i"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("069C10","OPPO Enco R3 Pro",listOf("OPPO Enco R3 Pro"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Galactic Monologue"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("06A010","OPPO Enco Buds3 Pro+",listOf("OPPO Enco Buds3 Pro+"),"OPPO",true,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("06A450","OPPO Enco Buds3",listOf("OPPO Enco Buds3"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("06A850","OPPO Enco Buds3 Pro",listOf("OPPO Enco Buds3 Pro"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("06AC50","OPPO Enco R4",listOf("OPPO Enco R4"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("06B050","OPPO Enco Air4（新声版）",listOf("OPPO Enco Air4（新声版）"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("06B450","OPPO Enco R5",listOf("OPPO Enco R5","OPPO Enco xiapu OF"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(2,"Bass boost"),OneplusPreset(1,"Clear vocals")),true),
    OneplusModel("06B810","OPPO Enco Clip",listOf("OPPO Enco Clip"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Default"),OneplusPreset(1,"Vibrant"),OneplusPreset(2,"Pure vocals")),true),
    OneplusModel("06BC10","OPPO Enco X3s",listOf("OPPO Enco X3s"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"),OneplusNoiseChild(7,"smart"))),OneplusNoiseMode(11,"auto",listOf()),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(1,"Pure vocals"),OneplusPreset(2,"Thundering bass"),OneplusPreset(3,"Dynaudio featured")),true),
    OneplusModel("06C010","OPPO Enco Free4（丹拿版）",listOf("OPPO Enco Free4（丹拿版）"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"),OneplusNoiseChild(7,"smart"))),OneplusNoiseMode(11,"auto",listOf()),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(1,"Pure vocals"),OneplusPreset(2,"Thundering bass"),OneplusPreset(3,"Dynaudio featured")),true),
    OneplusModel("06C410","OPPO Enco Air5 Pro",listOf("OPPO Enco Air5 Pro","OPPO Enco Einstein 1","OPPO Enco Einstein 3"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(2,"Pure vocals"),OneplusPreset(1,"Thundering bass")),true),
    OneplusModel("06C810","OPPO Enco Air5s",listOf("OPPO Enco Air5s","OPPO Enco Laplace 1","OPPO Enco Laplace 2"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(2,"Pure vocals"),OneplusPreset(1,"Thundering bass")),true),
    OneplusModel("06D810","OPPO Enco Air5",listOf("OPPO Enco Air5","OPPO Enco ohm DO","OPPO Enco ohm EX","OPPO Enco ohm"),"OPPO",false,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(1,"Pure vocals"),OneplusPreset(2,"Thundering bass")),true),
    OneplusModel("06E010","OPPO Enco Clip2",listOf("OPPO Enco Clip2","OPPO Enco Nobel"),"OPPO",false,listOf(),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(3,"Vibrant"),OneplusPreset(2,"Pure vocals"),OneplusPreset(4,"Dynaudio featured")),true),
    OneplusModel("06E410","OnePlus Buds Clip",listOf("OnePlus Buds Clip","OnePlus Open Nobel"),"OnePlus",true,listOf(),listOf(OneplusPreset(0,"Balanced (Default)"),OneplusPreset(3,"Vibrant"),OneplusPreset(2,"Clear Vocals"),OneplusPreset(4,"Dynaudio featured")),true),
    OneplusModel("06E810","OPPO Enco Air5s（星光版）",listOf("OPPO Enco Air5s（星光版）","OPPO Enco Laplace 3"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(2,"Pure vocals"),OneplusPreset(1,"Thundering bass")),true),
    OneplusModel("06EC10","OPPO Enco X4",listOf("OPPO Enco X4","OPPO Enco Bohr"),"OPPO",true,listOf(OneplusNoiseMode(1,"noise_cancelling",listOf(OneplusNoiseChild(7,"smart"),OneplusNoiseChild(4,"strong"),OneplusNoiseChild(5,"moderate"),OneplusNoiseChild(6,"light"))),OneplusNoiseMode(11,"auto",listOf(OneplusNoiseChild(12,"less_noise"),OneplusNoiseChild(13,"standard_noise"),OneplusNoiseChild(14,"more_noise"))),OneplusNoiseMode(0,"off",listOf(OneplusNoiseChild(3,"off"))),OneplusNoiseMode(2,"transparency",listOf(OneplusNoiseChild(8,"transparency")))),listOf(OneplusPreset(0,"Dynaudio original sound"),OneplusPreset(7,"Dynaudio high-resolution"),OneplusPreset(2,"Pure vocals"),OneplusPreset(1,"Crisp highs"),OneplusPreset(3,"Thundering bass")),true),
    OneplusModel("06F010","OPPO Enco Air4s",listOf("OPPO Enco Air4s"),"OPPO",true,listOf(OneplusNoiseMode(0,"noise_cancelling",listOf()),OneplusNoiseMode(1,"off",listOf()),OneplusNoiseMode(2,"transparency",listOf())),listOf(OneplusPreset(0,"Nature Balance"),OneplusPreset(1,"Bass boost"),OneplusPreset(2,"Clear vocals")),true),
    OneplusModel("06F450","OPPO Enco Buds3s",listOf("OPPO Enco Buds3s"),"OPPO",true,listOf(),listOf(OneplusPreset(0,"Ultimate sound"),OneplusPreset(2,"Pure vocals"),OneplusPreset(1,"Thundering bass")),true),
)
    fun byId(id: String): OneplusModel? =
        ALL.filter { it.id.equals(id, ignoreCase = true) }
            .let { matches -> matches.firstOrNull { !it.hidden } ?: matches.firstOrNull() }

    fun fromName(name: String?): OneplusModel? {
        val raw = name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val normalized = normalize(raw)
        val named = ALL.flatMap { model -> model.names.map { it to model } }
            .sortedByDescending { it.first.length }
        named.firstOrNull { it.first.equals(raw, ignoreCase = true) }?.let { return it.second }
        named.firstOrNull { normalize(it.first) == normalized }?.let { return it.second }
        return named.firstOrNull { normalized.contains(normalize(it.first)) }?.second
    }

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9+]+"), " ").trim()
}
