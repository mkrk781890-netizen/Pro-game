package com.autonomous.ai.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import com.autonomous.ai.CloudSuperBrainEngine
import com.autonomous.ai.SelfHealingGuardEngine
import com.autonomous.ai.service.MultiTouchEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

enum class HudButton {
    JOYSTICK, FIRE, SCOPE, JUMP, CROUCH, PRONE, SPRINT,
    GLOO_WALL, MEDKIT, GRENADE, WEAPON_1, WEAPON_2, MELEE, LOOT, DRIVE, REVIVE
}

object AutoHudEngine {
    private val discoveredRatios = mutableMapOf(
        HudButton.JOYSTICK to PointF(0.16f, 0.74f),
        HudButton.FIRE to PointF(0.86f, 0.72f),
        HudButton.SCOPE to PointF(0.92f, 0.48f),
        HudButton.JUMP to PointF(0.92f, 0.62f),
        HudButton.CROUCH to PointF(0.84f, 0.86f),
        HudButton.PRONE to PointF(0.75f, 0.88f),
        HudButton.SPRINT to PointF(0.14f, 0.44f),
        HudButton.GLOO_WALL to PointF(0.72f, 0.76f),
        HudButton.MEDKIT to PointF(0.64f, 0.86f),
        HudButton.GRENADE to PointF(0.64f, 0.74f),
        HudButton.WEAPON_1 to PointF(0.82f, 0.14f),
        HudButton.WEAPON_2 to PointF(0.89f, 0.14f),
        HudButton.MELEE to PointF(0.95f, 0.14f),
        HudButton.LOOT to PointF(0.68f, 0.52f),
        HudButton.DRIVE to PointF(0.76f, 0.52f),
        HudButton.REVIVE to PointF(0.50f, 0.64f)
    )

    fun refineHudFromScreenBuffer(pixels: ByteArray, width: Int, height: Int, rowStride: Int) {
        if (width <= 0 || height <= 0) return
        var maxBrightX = (width * 0.86f).toInt()
        var maxBrightY = (height * 0.72f).toInt()
        var bestScore = 0

        val startX = (width * 0.76f).toInt()
        val endX = (width * 0.96f).toInt()
        val startY = (height * 0.58f).toInt()
        val endY = (height * 0.84f).toInt()

        for (y in startY until endY step 8) {
            val rowOffset = y * rowStride
            for (x in startX until endX step 8) {
                val idx = rowOffset + x * 4
                if (idx + 2 < pixels.size) {
                    val r = pixels[idx].toInt() and 0xFF
                    val g = pixels[idx + 1].toInt() and 0xFF
                    val b = pixels[idx + 2].toInt() and 0xFF
                    val lum = r + g + b
                    if (lum > 680 && lum > bestScore) {
                        bestScore = lum
                        maxBrightX = x
                        maxBrightY = y
                    }
                }
            }
        }
        if (bestScore > 680) {
            discoveredRatios[HudButton.FIRE] = PointF(maxBrightX.toFloat() / width, maxBrightY.toFloat() / height)
        }
    }

    fun getPoint(context: Context, button: HudButton): PointF {
        val dm = context.resources.displayMetrics
        val ratio = discoveredRatios[button] ?: PointF(0.5f, 0.5f)
        return PointF(dm.widthPixels * ratio.x, dm.heightPixels * ratio.y)
    }
}

data class LiveScreenState(
    val playerHpPercent: Int = 100,
    val enemyDetected: Boolean = false,
    val enemyXRatio: Float = 0.5f,
    val enemyHeadYRatio: Float = 0.36f,
    val isEnemyClose: Boolean = false,
    val isEnemyKnocked: Boolean = false,
    val redDamageEdgeAlert: Boolean = false,
    val damageFromLeft: Boolean = false,
    val damageFromRight: Boolean = false,
    val miniMapRedDotActive: Boolean = false,
    val multiDirectionAttack: Boolean = false,
    val teammateVisible: Boolean = false,
    val teammateNeedsRevive: Boolean = false,
    val lootCrateNearby: Boolean = false,
    val lobbyStartVisible: Boolean = false,
    val killConfirmedBanner: Boolean = false,
    val booyahBannerDetected: Boolean = false
)

object VisionEngine {
    val liveState = MutableStateFlow(LiveScreenState())
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var visionThread: HandlerThread? = null
    private var reusableBuffer: ByteArray? = null
    private var frameCounter = 0L
    private var lastKillTimestamp = 0L
    private var lastBooyahTimestamp = 0L

    fun start(context: Context, resultCode: Int, data: Intent) {
        stop()
        try {
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return
            val projection = mpm.getMediaProjection(resultCode, data) ?: return
            mediaProjection = projection

            val dm = context.resources.displayMetrics
            val w = (dm.widthPixels / 2).coerceAtLeast(360)
            val h = (dm.heightPixels / 2).coerceAtLeast(640)

            visionThread = HandlerThread("ZeroAllocVisionThread", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
            val handler = Handler(visionThread!!.looper)

            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stop()
                }
            }, handler)

            imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        frameCounter++
                        val planes = image.planes
                        if (planes.isNotEmpty()) {
                            val firstPlane = planes.first()
                            val buffer = firstPlane.buffer
                            val rowStride = firstPlane.rowStride
                            val size = buffer.remaining()
                            if (reusableBuffer == null || reusableBuffer!!.size < size) {
                                reusableBuffer = ByteArray(size)
                            }
                            buffer.get(reusableBuffer!!, 0, size)
                            analyzePixelsZeroCopy(reusableBuffer!!, w, h, rowStride)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        try { image.close() } catch (_: Throwable) { }
                    }
                }, handler)
            }

            virtualDisplay = projection.createVirtualDisplay(
                "ProBotVisionDisplay", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader!!.surface, null, handler
            )
        } catch (_: Throwable) {
            stop()
        }
    }

    private fun analyzePixelsZeroCopy(pixels: ByteArray, w: Int, h: Int, rowStride: Int) {
        if (frameCounter % 60L == 1L) {
            AutoHudEngine.refineHudFromScreenBuffer(pixels, w, h, rowStride)
        }

        var redEnemyScore = 0
        var enemySumX = 0L
        var minEnemyY = h
        var teammateGreenBlue = 0
        var leftEdgeDamage = 0
        var rightEdgeDamage = 0
        var miniMapRedDots = 0
        var lootGoldGlow = 0
        var centerKillBadgePixels = 0
        var booyahGoldBannerPixels = 0

        val scanStartX = (w * 0.18f).toInt()
        val scanEndX = (w * 0.82f).toInt()
        val scanStartY = (h * 0.15f).toInt()
        val scanEndY = (h * 0.78f).toInt()

        for (y in scanStartY until scanEndY step 6) {
            val rowOff = y * rowStride
            for (x in scanStartX until scanEndX step 6) {
                val idx = rowOff + x * 4
                if (idx + 2 >= pixels.size) continue
                val r = pixels[idx].toInt() and 0xFF
                val g = pixels[idx + 1].toInt() and 0xFF
                val b = pixels[idx + 2].toInt() and 0xFF

                if (r > 195 && g < 75 && b < 75) {
                    redEnemyScore++
                    enemySumX += x
                    if (y < minEnemyY) minEnemyY = y
                    if (x in (w * 0.42f).toInt()..(w * 0.58f).toInt() && y in (h * 0.65f).toInt()..(h * 0.82f).toInt()) {
                        centerKillBadgePixels++
                    }
                } else if ((g > 200 && r < 90) || (b > 210 && r < 90 && y < h * 0.35f)) {
                    teammateGreenBlue++
                } else if (r > 215 && g > 180 && b < 80) {
                    lootGoldGlow++
                    if (x in (w * 0.30f).toInt()..(w * 0.70f).toInt() && y in (h * 0.25f).toInt()..(h * 0.48f).toInt()) {
                        booyahGoldBannerPixels++
                    }
                }
            }
        }

        for (y in (h * 0.2f).toInt() until (h * 0.8f).toInt() step 10) {
            val leftIdx = y * rowStride + 12 * 4
            val rightIdx = y * rowStride + (w - 12) * 4
            if (rightIdx + 2 < pixels.size && leftIdx >= 0) {
                if ((pixels[leftIdx].toInt() and 0xFF) > 205 && (pixels[leftIdx + 1].toInt() and 0xFF) < 65) leftEdgeDamage++
                if ((pixels[rightIdx].toInt() and 0xFF) > 205 && (pixels[rightIdx + 1].toInt() and 0xFF) < 65) rightEdgeDamage++
            }
        }

        val mapEndX = (w * 0.22f).toInt()
        val mapEndY = (h * 0.26f).toInt()
        for (y in 12 until mapEndY step 5) {
            val rowOff = y * rowStride
            for (x in 12 until mapEndX step 5) {
                val idx = rowOff + x * 4
                if (idx + 2 < pixels.size) {
                    val r = pixels[idx].toInt() and 0xFF
                    val g = pixels[idx + 1].toInt() and 0xFF
                    val b = pixels[idx + 2].toInt() and 0xFF
                    if (r > 220 && g < 55 && b < 55) miniMapRedDots++
                }
            }
        }

        var hpWhitePixels = 0
        val hpY = (h * 0.91f).toInt()
        val hpStartX = (w * 0.36f).toInt()
        val hpEndX = (w * 0.64f).toInt()
        var hpTotal = 0
        for (x in hpStartX until hpEndX step 4) {
            hpTotal++
            val idx = hpY * rowStride + x * 4
            if (idx + 2 < pixels.size) {
                val r = pixels[idx].toInt() and 0xFF
                val g = pixels[idx + 1].toInt() and 0xFF
                if (r > 190 && g > 190) hpWhitePixels++
            }
        }
        val hpPercent = if (hpTotal > 0) ((hpWhitePixels * 100) / hpTotal).coerceIn(5, 100) else 100

        val now = System.currentTimeMillis()
        val isKillBanner = centerKillBadgePixels >= 10
        if (isKillBanner && now - lastKillTimestamp > 3500L) {
            lastKillTimestamp = now
            SelfHealingGuardEngine.killsCount.value += 1
        }
        val isBooyahBanner = booyahGoldBannerPixels >= 55
        if (isBooyahBanner && now - lastBooyahTimestamp > 20000L) {
            lastBooyahTimestamp = now
            SelfHealingGuardEngine.booyahsCount.value += 1
            SelfHealingGuardEngine.matchesCount.value += 1
        }

        val totalEdgeDamage = leftEdgeDamage + rightEdgeDamage
        val isTeammate = teammateGreenBlue > 18 && redEnemyScore < 12
        val hasEnemy = redEnemyScore >= 10 && !isTeammate
        val ex = if (redEnemyScore > 0) (enemySumX.toFloat() / redEnemyScore) / w else 0.5f
        val headY = if (redEnemyScore > 0) (minEnemyY.toFloat() / h) else 0.36f

        liveState.value = LiveScreenState(
            playerHpPercent = hpPercent,
            enemyDetected = hasEnemy,
            enemyXRatio = ex.coerceIn(0.15f, 0.85f),
            enemyHeadYRatio = headY.coerceIn(0.15f, 0.70f),
            isEnemyClose = redEnemyScore > 45,
            isEnemyKnocked = hasEnemy && headY > 0.54f,
            redDamageEdgeAlert = totalEdgeDamage > 6,
            damageFromLeft = leftEdgeDamage > rightEdgeDamage + 3,
            damageFromRight = rightEdgeDamage > leftEdgeDamage + 3,
            miniMapRedDotActive = miniMapRedDots in 2..18,
            multiDirectionAttack = leftEdgeDamage > 5 && rightEdgeDamage > 5,
            teammateVisible = isTeammate,
            teammateNeedsRevive = isTeammate && teammateGreenBlue > 40,
            lootCrateNearby = lootGoldGlow > 22 && !hasEnemy,
            lobbyStartVisible = lootGoldGlow > 60 && !hasEnemy && hpPercent > 90 && !isBooyahBanner,
            killConfirmedBanner = isKillBanner,
            booyahBannerDetected = isBooyahBanner
        )
    }

    fun getMediaProjection(): MediaProjection? = mediaProjection

    fun stop() {
        try { virtualDisplay?.release() } catch (_: Throwable) { }
        try { imageReader?.close() } catch (_: Throwable) { }
        try { mediaProjection?.stop() } catch (_: Throwable) { }
        try { visionThread?.quitSafely() } catch (_: Throwable) { }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        visionThread = null
    }
}

data class AudioThreatState(
    val loudGunfireDirection: String = "NONE"
)

object AudioRadarEngine {
    val audioState = MutableStateFlow(AudioThreatState())
    private var audioRecord: AudioRecord? = null
    private var radarJob: Job? = null

    @SuppressLint("MissingPermission")
    fun start(projection: MediaProjection?) {
        stop()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || projection == null) return
        try {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(16000)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            audioRecord = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf.coerceAtLeast(2048))
                .setAudioPlaybackCaptureConfig(config)
                .build()

            audioRecord?.startRecording()
            radarJob = CoroutineScope(Dispatchers.Default).launch {
                val pcm = ShortArray(1024)
                while (isActive) {
                    val read = audioRecord?.read(pcm, 0, pcm.size) ?: 0
                    if (read > 1) {
                        var leftEnergy = 0L
                        var rightEnergy = 0L
                        var peak = 0
                        var i = 0
                        while (i + 1 < read) {
                            val l = abs(pcm[i].toInt())
                            val r = abs(pcm[i + 1].toInt())
                            leftEnergy += l
                            rightEnergy += r
                            if (l > peak) peak = l
                            if (r > peak) peak = r
                            i += 2
                        }
                        val dir = when {
                            peak > 22000 && leftEnergy > rightEnergy * 1.8 -> "LEFT"
                            peak > 22000 && rightEnergy > leftEnergy * 1.8 -> "RIGHT"
                            else -> "NONE"
                        }
                        audioState.value = AudioThreatState(loudGunfireDirection = dir)
                    }
                }
            }
        } catch (_: Throwable) { }
    }

    fun stop() {
        try { radarJob?.cancel() } catch (_: Throwable) { }
        try { audioRecord?.stop() } catch (_: Throwable) { }
        try { audioRecord?.release() } catch (_: Throwable) { }
        radarJob = null
        audioRecord = null
    }
}

object TacticalCombatEngine {
    private var loopJob: Job? = null
    private var jiggleLeft = true
    private var burstCounter = 0
    private var lastSnapTurnTime = 0L

    fun start(context: Context, targetPackage: String) {
        stop()
        loopJob = CoroutineScope(Dispatchers.Default).launch {
            while (isActive) {
                try {
                    SelfHealingGuardEngine.checkPhoneCallState(context)
                    if (SelfHealingGuardEngine.isCallPaused.value) {
                        delay(300)
                        continue
                    }

                    val fgPkg = SelfHealingGuardEngine.activeForegroundApp.value
                    if (fgPkg.isNotEmpty() && fgPkg != targetPackage && fgPkg != context.packageName) {
                        delay(350)
                        continue
                    }

                    val touch = MultiTouchEngine.instance
                    if (touch == null) {
                        delay(120)
                        continue
                    }

                    if (!CloudSuperBrainEngine.isOnline(context)) {
                        touch.tapButton(HudButton.CROUCH)
                        delay(400)
                        continue
                    }

                    val now = System.currentTimeMillis()
                    val screen = VisionEngine.liveState.value
                    val audio = AudioRadarEngine.audioState.value
                    val hp = screen.playerHpPercent

                    if (screen.lobbyStartVisible || screen.booyahBannerDetected) {
                        touch.tapPercent(0.86f, 0.88f)
                        delay(600)
                        continue
                    }

                    if (screen.teammateNeedsRevive && !screen.enemyDetected) {
                        touch.tapButton(HudButton.REVIVE)
                        delay(400)
                        continue
                    }

                    if (screen.enemyDetected) {
                        if (hp < 25 && !screen.isEnemyKnocked) {
                            touch.tapButton(HudButton.CROUCH)
                            touch.tapButton(HudButton.GLOO_WALL)
                            delay(80)
                            touch.tapButton(HudButton.MEDKIT)
                            delay(500)
                            continue
                        }

                        if (screen.isEnemyClose) {
                            touch.tapButton(HudButton.WEAPON_2)
                        } else {
                            touch.tapButton(HudButton.WEAPON_1)
                            touch.tapButton(HudButton.SCOPE)
                        }

                        val joyDirX = if (jiggleLeft) -0.07f else 0.07f
                        jiggleLeft = !jiggleLeft
                        touch.dragJoystick(joyDirX, -0.02f, 95L)

                        burstCounter++
                        if (screen.isEnemyClose && burstCounter % 3 == 0) {
                            touch.tapButton(HudButton.JUMP)
                        } else if (screen.isEnemyClose && burstCounter % 5 == 0) {
                            touch.tapButton(HudButton.PRONE)
                        }

                        val headElevationFactor = (0.55f - screen.enemyHeadYRatio).coerceIn(0.05f, 0.35f)
                        val dynamicDragHeight = if (screen.isEnemyClose) {
                            (0.11f + headElevationFactor * 0.25f).coerceIn(0.12f, 0.19f)
                        } else {
                        (0.07f + headElevationFactor * 0.18f).coerceIn(0.08f, 0.13f)
                    }
                    touch.performDragHeadshot(dynamicDragHeight, 105L)

                    if (screen.multiDirectionAttack && burstCounter % 4 == 0) {
                        touch.swipeCamera(0.32f, 0f, 90L)
                    }
                    delay(35)
                    continue
                }

                if (now - lastSnapTurnTime > 3000L) {
                    if (screen.damageFromLeft || audio.loudGunfireDirection == "LEFT") {
                        lastSnapTurnTime = now
                        touch.swipeCamera(-0.30f, 0f, 75L)
                    } else if (screen.damageFromRight || audio.loudGunfireDirection == "RIGHT") {
                        lastSnapTurnTime = now
                        touch.swipeCamera(0.30f, 0f, 75L)
                    }
                }

                if (screen.lootCrateNearby && !screen.redDamageEdgeAlert) {
                    touch.tapButton(HudButton.LOOT)
                    delay(120)
                }

                touch.tapButton(HudButton.MELEE)
                touch.dragJoystick(0f, -0.12f, 240L)
                if (screen.miniMapRedDotActive && Random.nextInt(10) > 6) {
                    val scanDir = if (Random.nextBoolean()) 0.20f else -0.20f
                    touch.swipeCamera(scanDir, 0f, 95L)
                }
                delay(75)
            } catch (_: Throwable) {
                delay(200)
            }
        }
    }
}

    fun stop() {
        try { loopJob?.cancel() } catch (_: Throwable) { }
        loopJob = null
    }
}
