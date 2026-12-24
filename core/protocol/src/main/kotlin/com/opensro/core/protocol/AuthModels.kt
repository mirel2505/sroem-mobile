package com.opensro.core.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

@Serializable
data class ServerRecord(
    val id: String,
    val name: String,
    val onlinePlayers: Int = 0,
    val capacity: Int = 0,
    val nativeServerId: Int = 0,
    val nativeFarmId: Int = 0,
    val isTest: Boolean = false,
    val operating: Boolean = true,
    val comingSoon: Boolean = false,
    val transportUrl: String = "",
)

@Serializable
data class LoginRequest(
    val id: String,
    val password: String,
    val serverId: String,
    val divisionId: String? = null,
)

@Serializable
data class LoginResponseDto(
    val ok: Boolean = false,
    val code: String? = null,
    val message: String? = null,
    val sessionToken: String? = null,
    val divisionId: String? = null,
    val transportUrl: String? = null,
    val transportRoute: Boolean? = null,
    val nextScene: String? = null,
    val nativeServerName: String? = null,
    val blockReason: String? = null,
    val blockEnd: String? = null,
)

@Serializable
data class LoginSession(
    val apiBase: String,
    val sessionToken: String,
    val divisionId: String,
    val transportUrl: String,
    val edgeRoute: Boolean,
    val nativeServerName: String? = null,
)

@Serializable
data class CharacterSummary(
    val id: Long = 0L,
    val name: String,
    val level: Int = 1,
    val raceIndex: Int = 0,
    val maxHp: Int = 0,
    val maxMp: Int = 0,
    val currentHp: Double? = null,
    val currentMp: Double? = null,
    val experiencePercent: Double = 0.0,
    val skillPoints: Long = 0L,
    val statPoints: Int = 0,
    val regionId: Int? = null,
    val deletePending: Boolean = false,
)

@Serializable
data class CharacterRosterResponseDto(
    val characterRosterContractVersion: Int = 0,
    val action: Int = 0,
    val nativeResult: Int = 0,
    val characters: List<CharacterSummary> = emptyList(),
)

@Serializable
data class EnterWorldTokenRequest(
    val characterName: String,
    val divisionId: String,
)

@Serializable
data class MintTokenResponseDto(
    val ok: Boolean = false,
    val token: String? = null,
    val code: String? = null,
    val message: String? = null,
)

@Serializable
data class OutdatedProtocolDto(
    val error: String? = null,
    val protocol: Int? = null,
)

@Serializable
data class ReferencesDescriptor(
    val path: String,
    val sha256: String,
    val bytes: Int,
)

@Serializable
data class WorldReferencesDto(
    val referencesVersion: Int = 0,
    val skillLifecycleVersion: Int = 0,
    val refSkillSnapshot: List<RefSkillDto>? = null,
    val refItemSnapshot: List<RefItemDto>? = null,
    val refObjSnapshot: List<RefObjDto>? = null,
)

@Serializable
data class RefSkillUiDto(
    val name: String? = null,
    val cooldownMs: Int = 0,
    val targetRequired: Boolean = false,
    val groundTarget: Boolean = false,
    val spCost: Int = 0,
    val trainable: Boolean = false,
)

@Serializable
data class RefSkillDto(
    val id: Int,
    val group: Int = 0,
    val level: Int = 0,
    val name: String? = null,
    val token: Boolean = false,
    val status: Boolean = false,
    val cooldownMs: Int = 0,
    val targetRequired: Boolean = false,
    val mp: Int = 0,
    val mpPercent: Int = 0,
    val passive: Boolean = false,
    val groundTarget: Boolean = false,
    val basicAttack: Boolean = false,
    val targets: Int = 0,
    val ui: RefSkillUiDto? = null,
) {
    val effectiveName: String?
        get() = ui?.name?.takeIf { it.isNotBlank() } ?: name

    val effectiveCooldownMs: Int
        get() = if (cooldownMs > 0) cooldownMs else ui?.cooldownMs ?: 0

    val effectiveTargetRequired: Boolean
        get() = targetRequired || (ui?.targetRequired == true)
}

@Serializable
data class RefItemDto(
    val refObjId: Int,
    val typeFlags: Int = 0,
    val name: String? = null,
    val codename: String? = null,
    val rent: Boolean = false,
)

@Serializable
data class RefObjDto(
    val refObjId: Int,
    val kind: String,
    val tidWord: Int = 0,
    val name: String? = null,
    val codename: String? = null,
    val level: Int = 0,
    val maxHp: Long = 0L,
    val teleport: JsonElement? = null,
)

@Serializable
data class EnterWorldWrapperDto(
    val v: Int = 1,
    val bootstrap: EnterWorldBootstrapDto? = null,
    val references: ReferencesDescriptor? = null,
)

@Serializable
data class EnterWorldBootstrapDto(
    val protocolVersion: Int = 0,
    val nativeResult: Int = 0,
    val sessionConstants: String? = null,
    val localPlayerEntry: LocalPlayerEntryDto? = null,
    val character: BootstrapCharacterDto? = null,
    val inventorySlotCount: Int = 45,
    val equipmentSlotCount: Int = 13,
    val equipItems: List<BootstrapItemRowDto>? = null,
    val avatarItems: List<BootstrapItemRowDto>? = null,
    val refSkillSnapshot: List<RefSkillDto>? = null,
    val refItemSnapshot: List<RefItemDto>? = null,
    val refObjSnapshot: List<RefObjDto>? = null,
)

@Serializable
data class LocalPlayerEntryDto(
    val modelRef: Int = 0,
    val walkSpeed: Float = 20f,
    val runSpeed: Float = 50f,
    val pvpState: Int = 0,
    val startProfile: StartProfileDto? = null,
)

@Serializable
data class StartProfileDto(
    val regionId: Int = 0,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val angle: Int = 0,
)

@Serializable
data class BootstrapCharacterDto(
    val name: String = "",
    val level: Int? = null,
    val maxLevel: Int? = null,
    val hp: Long? = null,
    val mp: Long? = null,
    val currentHp: Long? = null,
    val currentMp: Long? = null,
    val maxHp: Long? = null,
    val maxMp: Long? = null,
    val gold: JsonElement? = null,
    val experience: JsonElement? = null,
    val skillPoints: Long? = null,
    val statPoints: Int? = null,
    val berserkGauge: Int? = null,
    val berserkPoints: Int? = null,
    val skills: List<Int>? = null,
    val quickSlots: JsonArray? = null,
)

@Serializable
data class BootstrapItemRowDto(
    val slot: Int,
    val refObjId: Int,
    val body: List<Int>? = null,
)
