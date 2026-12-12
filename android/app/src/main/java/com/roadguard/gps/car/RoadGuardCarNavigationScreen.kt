package com.roadguard.gps.car

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.roadguard.core.EnforcementCategory
import com.roadguard.core.GeoPoint
import com.roadguard.core.ManeuverType
import com.roadguard.core.SpeedLimitKind
import com.roadguard.gps.location.RoadGuardLocationService
import com.roadguard.gps.navigation.NavigationUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Pantalla oficial Android Auto basada en NavigationTemplate.
 * Cumple los límites de distracción: sin entrada de texto, máx. 3 acciones en barra,
 * contraste nocturno/diurno alto y prohibición absoluta de proyectar feed de cámara ROAD AI.
 */
class RoadGuardCarNavigationScreen(carContext: CarContext) : Screen(carContext) {

    private val surfaceLock = Any()
    private var activeSurface: Surface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var observationJob: Job? = null
    private var lastInvalidateMs: Long = 0L

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            synchronized(surfaceLock) {
                activeSurface = surfaceContainer.surface
                surfaceWidth = surfaceContainer.width
                surfaceHeight = surfaceContainer.height
            }
            renderCarSurface()
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            synchronized(surfaceLock) {
                activeSurface = null
                surfaceWidth = 0
                surfaceHeight = 0
            }
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            renderCarSurface()
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
                startObservingNavigationState()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                observationJob?.cancel()
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
            }
        })
    }

    override fun onGetTemplate(): Template {
        val state = CarNavigationStateBridge.uiState.value
        val telemetry = RoadGuardLocationService.telemetryFlow.value
        val turn = CarNavigationStateBridge.turnProgress.value

        val speedKmh = state?.currentSpeedKmh ?: telemetry?.speedKmh ?: 0
        val maneuverDist = turn?.nextManeuverDistanceMeters ?: state?.nextManeuverDistanceMeters
        val maneuverText = turn?.nextManeuverText
            ?: state?.nextManeuverText
            ?: "Conducción libre · Alertas ROADGUARD activas"
        val roadName = turn?.currentRoadName
            ?: state?.currentRoadName
            ?: "Vía actual"

        val templateBuilder = NavigationTemplate.Builder()
            .setBackgroundColor(CarColor.createCustom(0xFF0B0F14.toInt(), 0xFF0B0F14.toInt()))

        // Mostrar tarjeta RoutingInfo cuando hay guía activa o demostración
        if (maneuverDist != null && maneuverDist >= 0) {
            val maneuverType = mapCarManeuverType(turn?.activeStep?.maneuverType)
            val maneuverBuilder = Maneuver.Builder(maneuverType)
            turn?.roundaboutExitNumber?.let { maneuverBuilder.setRoundaboutExitNumber(it) }

            val step = Step.Builder(CarText.create(maneuverText))
                .setManeuver(maneuverBuilder.build())
                .setRoad(roadName)
                .build()

            val stepDistance = buildCarDistance(maneuverDist)
            val routingInfo = RoutingInfo.Builder()
                .setCurrentStep(step, stepDistance)
                .build()
            templateBuilder.setNavigationInfo(routingInfo)

            val remainingMeters = turn?.remainingDistanceMeters ?: state?.remainingDistanceMeters ?: maneuverDist
            val etaMinutes = (turn?.etaMinutes ?: state?.etaMinutes ?: 1).coerceAtLeast(1)
            val etaEpochMs = System.currentTimeMillis() + etaMinutes * 60_000L
            val estimate = TravelEstimate.Builder(
                buildCarDistance(remainingMeters),
                DateTimeWithZone.create(etaEpochMs, TimeZone.getDefault())
            )
                .setRemainingTimeSeconds(etaMinutes * 60L)
                .build()
            templateBuilder.setDestinationTravelEstimate(estimate)
        }

        val isTracking = RoadGuardLocationService.isRunningFlow.value || (state?.isBackgroundServiceRunning == true)
        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(if (isTracking) "Pausar GPS" else "Iniciar GPS")
                    .setOnClickListener {
                        val next = !isTracking
                        CarNavigationStateBridge.onToggleTracking?.invoke(next) ?: run {
                            if (next) RoadGuardLocationService.start(carContext)
                            else RoadGuardLocationService.stop(carContext)
                        }
                        invalidate()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("${speedKmh} km/h")
                    .setOnClickListener { renderCarSurface() }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Cerrar")
                    .setOnClickListener { screenManager.pop() }
                    .build()
            )
            .build()

        templateBuilder.setActionStrip(actionStrip)
        return templateBuilder.build()
    }

    private fun startObservingNavigationState() {
        observationJob?.cancel()
        observationJob = lifecycleScope.launch {
            combine(
                CarNavigationStateBridge.uiState,
                RoadGuardLocationService.telemetryFlow,
                CarNavigationStateBridge.routePolyline
            ) { ui, tel, poly ->
                Triple(ui, tel, poly)
            }.collect {
                renderCarSurface()
                val now = System.currentTimeMillis()
                if (now - lastInvalidateMs >= TEMPLATE_THROTTLE_MS) {
                    lastInvalidateMs = now
                    invalidate()
                }
            }
        }
    }

    private fun renderCarSurface() {
        val surface: Surface
        val w: Int
        val h: Int
        synchronized(surfaceLock) {
            val s = activeSurface ?: return
            if (!s.isValid || surfaceWidth <= 0 || surfaceHeight <= 0) return
            surface = s
            w = surfaceWidth
            h = surfaceHeight
        }

        val state = CarNavigationStateBridge.uiState.value
        val telemetry = RoadGuardLocationService.telemetryFlow.value
        val polyline = CarNavigationStateBridge.routePolyline.value

        var canvas: Canvas? = null
        try {
            canvas = surface.lockCanvas(null)
            drawCarCanvas(canvas, w, h, state, telemetry, polyline)
        } catch (_: Exception) {
            // Superficie desconectada durante cambio de sesión Android Auto
        } finally {
            if (canvas != null) {
                runCatching { surface.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private fun drawCarCanvas(
        canvas: Canvas,
        width: Int,
        height: Int,
        state: NavigationUiState?,
        telemetry: RoadGuardLocationService.GnssTelemetry?,
        polyline: List<GeoPoint>
    ) {
        // Fondo Noche Asfalto #0B0F14 para evitar deslumbramiento en parabrisas
        canvas.drawColor(Color.parseColor("#0B0F14"))

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B2330")
            strokeWidth = 2f
        }
        val stepPx = (width / 8).coerceAtLeast(80)
        for (x in 0..width step stepPx) {
            canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), gridPaint)
        }
        for (y in 0..height step stepPx) {
            canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), gridPaint)
        }

        // Trazado simplificado de corredor de ruta cuando existe polilínea
        val centerX = width * 0.55f
        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#22D3EE")
            strokeWidth = 14f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        if (polyline.size >= 2) {
            val path = Path().apply {
                moveTo(centerX, height * 0.85f)
                lineTo(centerX, height * 0.50f)
                lineTo(centerX + 45f, height * 0.22f)
            }
            canvas.drawPath(path, routePaint)
        } else {
            canvas.drawLine(centerX, height * 0.85f, centerX, height * 0.28f, routePaint)
        }

        // Marcador del vehículo
        val puckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#34D399")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(centerX, height * 0.72f, 16f, puckPaint)

        // Bloque velocidad + disco límite R-301 (o "--" si UNKNOWN)
        val speedKmh = state?.currentSpeedKmh ?: telemetry?.speedKmh ?: 0
        val limitKmh = state?.speedEvaluation?.limitKmh
        val limitKind = state?.speedEvaluation?.limitKind ?: SpeedLimitKind.UNKNOWN
        val isOver = state?.speedEvaluation?.isOverThreshold == true

        val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isOver) Color.parseColor("#FF6B6B") else Color.parseColor("#F4F7FB")
            textSize = 72f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B4C2D6")
            textSize = 26f
        }
        canvas.drawText("$speedKmh km/h", 48f, height - 110f, speedPaint)
        canvas.drawText(
            if (state?.isGpsSignalLost == true || telemetry?.isSignalLost == true) {
                "Señal GPS limitada"
            } else {
                "Prevalece la señalización física"
            },
            48f,
            height - 65f,
            subPaint
        )

        // Disco R-301 derecho inferior
        val discCx = width - 115f
        val discCy = height - 115f
        val discBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val discRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (limitKind == SpeedLimitKind.UNKNOWN) Color.GRAY else Color.parseColor("#D32F2F")
            style = Paint.Style.STROKE
            strokeWidth = 14f
        }
        val discText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B111A")
            textSize = 44f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawCircle(discCx, discCy, 56f, discBg)
        canvas.drawCircle(discCx, discCy, 56f, discRing)
        val limitLabel = if (limitKind == SpeedLimitKind.UNKNOWN || limitKmh == null) "--" else limitKmh.toString()
        canvas.drawText(limitLabel, discCx, discCy + 15f, discText)

        // Alerta prioritaria activa en la parte superior derecha (sin cámara ni video)
        val topAlert = state?.activeAlerts?.firstOrNull() ?: state?.nextRadarAlert ?: state?.nextSignAlert
        if (topAlert != null) {
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (topAlert.element.enforcementCategory == EnforcementCategory.RADAR) {
                    Color.parseColor("#7F1D1D")
                } else {
                    Color.parseColor("#131922")
                }
                style = Paint.Style.FILL
            }
            val cardRect = Rect(40, 36, width - 40, 128)
            canvas.drawRect(cardRect, cardPaint)
            val alertTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 28f
                isFakeBoldText = true
            }
            val distM = topAlert.distanceMeters.roundToInt()
            canvas.drawText("${topAlert.messageEs} ($distM m)", 62f, 92f, alertTextPaint)
        }
    }

    private fun buildCarDistance(meters: Int): Distance {
        val safeMeters = meters.coerceAtLeast(0)
        return if (safeMeters >= 1000) {
            Distance.create(safeMeters / 1000.0, Distance.UNIT_KILOMETERS)
        } else {
            Distance.create(safeMeters.toDouble(), Distance.UNIT_METERS)
        }
    }

    private fun mapCarManeuverType(type: ManeuverType?): Int = when (type) {
        ManeuverType.DEPART -> Maneuver.TYPE_DEPART
        ManeuverType.SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT
        ManeuverType.LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT
        ManeuverType.SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT
        ManeuverType.SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
        ManeuverType.RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        ManeuverType.SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
        ManeuverType.ROUNDABOUT -> Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW
        ManeuverType.HIGHWAY_EXIT -> Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
        ManeuverType.ARRIVE -> Maneuver.TYPE_DESTINATION
        ManeuverType.STRAIGHT, null -> Maneuver.TYPE_STRAIGHT
    }

    companion object {
        private const val TEMPLATE_THROTTLE_MS = 1000L
    }
}
