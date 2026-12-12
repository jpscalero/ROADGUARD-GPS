import Foundation
import RoadGuardCore
#if canImport(AVFoundation)
import AVFoundation
#endif

/// Motor de locución TTS multilingüe (principal `es-ES`, soporte `ca`, `eu`, `gl`, `en`)
/// sobre `AVSpeechSynthesizer` y `AVAudioSession` con ducking multimedia (`.duckOthers`)
/// y cola jerárquica de 4 niveles de prioridad.
@MainActor
public final class VoiceAlertService: NSObject {

    private struct QueuedSpeechItem {
        let id: UUID
        let dedupKey: String
        let text: String
        let priority: AlertPriority
        let sequence: UInt64
    }

    private var queue: [QueuedSpeechItem] = []
    private var currentSpeaking: QueuedSpeechItem?
    private var sequenceCounter: UInt64 = 0
    private var recentSpokenTimestamps: [String: Date] = [:]

    public var audioOutputMode: AudioOutputMode = .AUTO_A2DP
    public var preferredLanguageCode: String = "es-ES"

    private static let repeatSuppressionSeconds: TimeInterval = 15.0

    #if canImport(AVFoundation)
    private let synthesizer = AVSpeechSynthesizer()
    #endif

    public override init() {
        super.init()
        #if canImport(AVFoundation)
        synthesizer.delegate = self
        #endif
    }

    public func dispatchAlerts(_ alerts: [ActiveAlert], preferences: AlertPreferences) {
        guard !alerts.isEmpty else { return }
        guard preferences.voiceEnabled else { return }

        for alert in alerts {
            let key = "\(alert.element.id):\(alert.element.category.rawValue):\(alert.priority.rawValue)"
            enqueueSpeech(
                dedupKey: key,
                text: alert.messageEs,
                priority: alert.priority
            )
        }
    }

    public func speakTestPhrase(mode: AudioOutputMode? = nil) {
        if let mode {
            audioOutputMode = mode
        }
        let phrase: String
        switch preferredLanguageCode {
        case "ca":
            phrase = "Prova d'àudio ROADGUARD GPS. Avís de veu actiu i clar."
        case "eu":
            phrase = "ROADGUARD GPS audio proba. Ahots bidezko abisua aktibo eta argi dago."
        case "gl":
            phrase = "Proba de audio ROADGUARD GPS. Aviso de voz activo e claro."
        case "en":
            phrase = "ROADGUARD GPS audio test. Voice guidance active and clear."
        default:
            phrase = "Prueba de audio ROADGUARD GPS. Aviso de voz activo y claro."
        }
        enqueueSpeech(
            dedupKey: "manual_test_\(Date().timeIntervalSince1970)",
            text: phrase,
            priority: .RELEVANT_SIGN,
            bypassRepeatSuppression: true
        )
    }

    public func enqueueSpeech(
        dedupKey: String,
        text: String,
        priority: AlertPriority,
        bypassRepeatSuppression: Bool = false
    ) {
        let now = Date()
        if !bypassRepeatSuppression {
            if let lastSpoken = recentSpokenTimestamps[dedupKey],
               now.timeIntervalSince(lastSpoken) < Self.repeatSuppressionSeconds {
                return
            }
            if currentSpeaking?.dedupKey == dedupKey || queue.contains(where: { $0.dedupKey == dedupKey }) {
                return
            }
        }

        recentSpokenTimestamps[dedupKey] = now
        pruneExpiredKeys(now: now)

        sequenceCounter += 1
        let item = QueuedSpeechItem(
            id: UUID(),
            dedupKey: dedupKey,
            text: text,
            priority: priority,
            sequence: sequenceCounter
        )

        if let active = currentSpeaking, priority < active.priority {
            // Interrumpe avisos de menor prioridad ante emergencia Nivel 1
            stopSpeakingNow()
        }

        queue.append(item)
        queue.sort { lhs, rhs in
            if lhs.priority != rhs.priority {
                return lhs.priority < rhs.priority
            }
            return lhs.sequence < rhs.sequence
        }

        processNextIfIdle()
    }

    public func stopAll() {
        queue.removeAll()
        stopSpeakingNow()
        deactivateAudioSession()
    }

    private func processNextIfIdle() {
        guard currentSpeaking == nil, !queue.isEmpty else {
            if currentSpeaking == nil && queue.isEmpty {
                deactivateAudioSession()
            }
            return
        }

        let next = queue.removeFirst()
        currentSpeaking = next

        #if canImport(AVFoundation)
        configureAudioSessionForNavigation()
        let utterance = AVSpeechUtterance(string: next.text)
        utterance.voice = resolveSpeechVoice()
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate * 1.03
        utterance.pitchMultiplier = 1.0
        synthesizer.speak(utterance)
        #else
        currentSpeaking = nil
        #endif
    }

    private func stopSpeakingNow() {
        #if canImport(AVFoundation)
        if synthesizer.isSpeaking {
            synthesizer.stopSpeaking(at: .immediate)
        }
        #endif
        currentSpeaking = nil
    }

    private func pruneExpiredKeys(now: Date) {
        recentSpokenTimestamps = recentSpokenTimestamps.filter { _, timestamp in
            now.timeIntervalSince(timestamp) <= Self.repeatSuppressionSeconds * 3.0
        }
    }

    #if canImport(AVFoundation)
    private func resolveSpeechVoice() -> AVSpeechSynthesisVoice? {
        let localeTag: String
        switch preferredLanguageCode {
        case "ca": localeTag = "ca-ES"
        case "eu": localeTag = "eu-ES"
        case "gl": localeTag = "gl-ES"
        case "en": localeTag = "en-GB"
        default: localeTag = "es-ES"
        }
        return AVSpeechSynthesisVoice(language: localeTag)
            ?? AVSpeechSynthesisVoice(language: "es-ES")
            ?? AVSpeechSynthesisVoice(language: "es")
    }

    private func configureAudioSessionForNavigation() {
        let session = AVAudioSession.sharedInstance()
        var options: AVAudioSession.CategoryOptions = [
            .duckOthers,
            .interruptSpokenAudioAndMixWithOthers
        ]
        switch audioOutputMode {
        case .AUTO_A2DP:
            options.insert(.allowBluetoothA2DP)
        case .BLUETOOTH_HFP_SCO:
            options.insert(.allowBluetooth)
        case .PHONE_SPEAKER:
            break
        }

        do {
            let mode: AVAudioSession.Mode = (audioOutputMode == .BLUETOOTH_HFP_SCO) ? .voiceChat : .voicePrompt
            try session.setCategory(.playback, mode: mode, options: options)
            if audioOutputMode == .PHONE_SPEAKER {
                try session.overrideOutputAudioPort(.speaker)
            } else {
                try session.overrideOutputAudioPort(.none)
            }
            try session.setActive(true)
        } catch {
            // Degradación silenciosa si la sesión de audio está ocupada por una llamada real
        }
    }

    private func deactivateAudioSession() {
        do {
            try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            // Ignorado si otra sesión del sistema retiene prioridad
        }
    }
    #else
    private func deactivateAudioSession() {}
    #endif
}

#if canImport(AVFoundation)
extension VoiceAlertService: AVSpeechSynthesizerDelegate {
    nonisolated public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor [weak self] in
            self?.currentSpeaking = nil
            self?.processNextIfIdle()
        }
    }

    nonisolated public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        Task { @MainActor [weak self] in
            self?.currentSpeaking = nil
            self?.processNextIfIdle()
        }
    }
}
#endif
