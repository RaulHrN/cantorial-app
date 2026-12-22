import CantorialCore
import SwiftUI

/// Listens to the microphone and says which chord is sounding.
@Observable
final class ChordListenModel {
    private(set) var chord: ChordFollower.Heard?
    private(set) var sounding = false
    private(set) var recent: [ChordFollower.Heard] = []
    private(set) var error: String?
    private let hold = MicHold()
    @ObservationIgnored private let follower = ChordFollower()
    @ObservationIgnored private let queue = DispatchQueue(label: "cantorial-chords", qos: .userInitiated)
    // Only touched on `queue`.
    @ObservationIgnored private var detector: ChordDetector?
    @ObservationIgnored private var detectorRate: Float = 0
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var busy = false
    @ObservationIgnored private var lastFrame: Int64 = 0

    func start() {
        guard timer == nil else { return }
        hold.set(true)
        lastFrame = MicEngine.shared.frames
        let t = Timer(timeInterval: 0.09, repeats: true) { [weak self] _ in self?.tick() }
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        hold.set(false)
    }

    func clear() {
        follower.clear()
        recent = []
    }

    private func tick() {
        let mic = MicEngine.shared
        if error != mic.error { error = mic.error }
        let frame = mic.frames
        guard !busy, frame != lastFrame, let block = mic.latest(8192) else { return }
        lastFrame = frame
        busy = true
        let rate = mic.analysisRate
        let db = mic.latestLevel()
        let gate = mic.gateDb
        let a4 = Prefs.shared.a4
        let now = HostClock.nowMs()
        queue.async { [weak self] in
            guard let self else { return }
            if self.detector == nil || self.detectorRate != rate {
                self.detector = ChordDetector(sampleRate: rate, windowSize: block.count)
                self.detectorRate = rate
            }
            guard let detector = self.detector else { return }
            detector.detect(block, a4: a4)
            // The next block waits for `busy`, so the detector is not in use here.
            DispatchQueue.main.async {
                self.follower.update(detector, db: db, gateDb: gate, nowMs: now)
                self.busy = false
                if self.chord != self.follower.current { self.chord = self.follower.current }
                if self.sounding != self.follower.sounding { self.sounding = self.follower.sounding }
                let last = Array(self.follower.history.suffix(6))
                if self.recent != last { self.recent = last }
            }
        }
    }
}

/// Chords by ear (microphone) and by hand (the guitar neck).
struct ChordsScreen: View {
    @Environment(Nav.self) var nav
    var prefs = Prefs.shared

    var body: some View {
        VStack(spacing: 0) {
            ChoiceGrid(
                items: [true, false], columns: 2, selected: { $0 == nav.chordListening },
                label: { $0 ? "Reconhecer" : "Calculadora" }, onSelect: { nav.chordListening = $0 }
            )
            if nav.chordListening {
                MicGate(title: "Preciso ouvir o instrumento") { ChordListenContent(naming: prefs.naming) }
            } else {
                NeckContent(naming: prefs.naming)
            }
        }
        .padding(.horizontal, screenPadding)
        .navigationTitle("Acordes")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                IconButton(icon: "slider.horizontal.3", label: "Ajustes") { nav.push(.settings) }
            }
        }
    }
}

private struct ChordListenContent: View {
    let naming: Naming
    @State var model = ChordListenModel()

    private var detail: String {
        if let error = model.error { return error }
        guard let chord = model.chord else { return "Toque um acorde no violão ou no teclado e deixe soar" }
        return chord.tones.map { chord.spell($0, naming) }.joined(separator: "  ·  ")
    }

    var body: some View {
        VStack(spacing: 0) {
            Spacer()
            Text(model.chord?.symbol ?? "—")
                .font(Typo.display)
                .lineLimit(1)
                .minimumScaleFactor(0.3)
                .foregroundStyle(model.sounding ? Palette.text : Palette.faint)
            Text(detail)
                .font(model.chord == nil ? Typo.small : Typo.heading)
                .foregroundStyle(Palette.muted)
                .multilineTextAlignment(.center)
                .padding(.top, 8)
            Spacer()
            HStack {
                Caps("Últimos acordes")
                Spacer()
                if !model.recent.isEmpty {
                    LinkText("limpar", color: Palette.muted) { model.clear() }
                }
            }
            HStack(spacing: 16) {
                ForEach(Array(model.recent.enumerated()), id: \.offset) { k, chord in
                    Text(chord.symbol)
                        .font(Typo.heading)
                        .lineLimit(1)
                        .foregroundStyle(k == model.recent.count - 1 ? Palette.text : Palette.muted)
                }
                Spacer()
            }
            .frame(height: 32)
            LevelBar(level: { MicEngine.shared.latestLevel() }).padding(.vertical, 12)
        }
        .frame(maxWidth: .infinity)
        .onAppear { model.start() }
        .onDisappear { model.stop() }
    }
}

private let fretHeight: CGFloat = 54
private let neckMargin: CGFloat = 26

private struct NeckContent: View {
    let naming: Naming
    @Environment(Nav.self) var nav
    @State var synth = Synth()

    var body: some View {
        let shape = nav.frets
        let untouched = shape.allSatisfy { $0 == 0 }
        let readings = untouched ? [] : Guitar.name(shape)
        let best = readings.first
        VStack(spacing: 0) {
            Text(best?.symbol ?? "—")
                .font(.system(size: 60, design: .serif))
                .lineLimit(1)
                .minimumScaleFactor(0.4)
                .foregroundStyle(best == nil ? Palette.faint : Palette.text)
            VStack(spacing: 2) {
                if let best {
                    Text(best.tones.indices.map { best.spell(best.tones[$0], naming) + " (" + best.functions[$0] + ")" }.joined(separator: "   "))
                        .font(Typo.label)
                        .foregroundStyle(Palette.text)
                }
                Text(detail(shape, untouched, readings)).font(Typo.small).foregroundStyle(Palette.muted)
            }
            .multilineTextAlignment(.center)
            .frame(minHeight: 58, alignment: .top)
            HStack(spacing: 0) {
                Text(Guitar.text(shape)).font(Typo.heading).foregroundStyle(Palette.muted).padding(.leading, neckMargin)
                Spacer()
                IconButton(icon: "play.fill", label: "Ouvir acorde") { strum(shape) }
                IconButton(icon: "arrow.counterclockwise", label: "Limpar o braço") {
                    nav.frets = [Int](repeating: 0, count: Guitar.strings)
                }
            }
            heads(shape, best)
            ScrollView { neck(shape, best) }
        }
        .onDisappear { synth.stop() }
    }

    private func detail(_ shape: [Int], _ untouched: Bool, _ readings: [ChordReading]) -> String {
        if untouched { return "Toque nas casas para desenhar o acorde. Corda sem dedo soa solta; toque no alto dela para abafar (X)." }
        guard let best = readings.first else {
            return Guitar.notes(shape).count < 2 ? "Um acorde precisa de pelo menos duas notas." : "Essas duas notas ainda não formam um acorde."
        }
        var parts: [String] = []
        if !best.missing.isEmpty { parts.append("sem a " + best.missing.joined(separator: " e a ")) }
        let others = readings.dropFirst().filter { $0.cost <= best.cost + 1.6 && $0.missing.isEmpty }.prefix(2)
        if !others.isEmpty { parts.append("também " + others.map(\.symbol).joined(separator: " ou ")) }
        return parts.joined(separator: "  ·  ")
    }

    private func strum(_ shape: [Int]) {
        let notes = Guitar.notes(shape)
        if notes.isEmpty { return }
        AudioSession.activate()
        synth.a4 = Prefs.shared.a4
        let events = notes.enumerated().map { NoteEvent($0.offset * 45, 1700 - $0.offset * 45, $0.element) }
        synth.start([SynthTrack(events, gain: 0.14, bright: true)], from: 0, until: 1900)
    }

    private func noteName(_ best: ChordReading?, _ midi: Int) -> String {
        best?.spell(midi % 12, naming) ?? NoteNames.name(midi, naming)
    }

    private func state(_ fret: Int) -> String {
        if fret == Guitar.muted { return "abafada" }
        return fret == 0 ? "solta" : "casa \(fret)"
    }

    /// Above the nut: X for muted strings, a ring with the note for open ones.
    private func heads(_ shape: [Int], _ best: ChordReading?) -> some View {
        HStack(spacing: 0) {
            ForEach(0..<Guitar.strings, id: \.self) { s in
                let fret = shape[s]
                Button {
                    // An open or fretted string is muted; a muted one sounds open again.
                    nav.frets[s] = fret == Guitar.muted ? 0 : Guitar.muted
                } label: {
                    Group {
                        if fret == Guitar.muted {
                            Text("X").font(Typo.heading).foregroundStyle(Palette.bad)
                        } else if fret == 0 {
                            Text(noteName(best, Guitar.tuning[s]))
                                .font(Typo.small)
                                .foregroundStyle(Palette.text)
                                .frame(width: 34, height: 34)
                                .overlay(Circle().stroke(Palette.accent, lineWidth: 1.5))
                        } else {
                            Text("|").font(Typo.small).foregroundStyle(Palette.faint)
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Corda \(Guitar.strings - s): \(state(fret))")
            }
        }
        .padding(.leading, neckMargin)
    }

    /// The neck, nut at the top and the 6th string on the left, as in chord diagrams.
    private func neck(_ shape: [Int], _ best: ChordReading?) -> some View {
        VStack(spacing: 0) {
            ForEach(1...Guitar.frets, id: \.self) { f in
                HStack(spacing: 0) {
                    Text("\(f)").font(Typo.small).foregroundStyle(Palette.muted).frame(width: neckMargin, alignment: .leading)
                    ForEach(0..<Guitar.strings, id: \.self) { s in
                        let on = shape[s] == f
                        Button { nav.frets[s] = on ? 0 : f } label: {
                            ZStack {
                                Color.clear
                                if on {
                                    Text(noteName(best, Guitar.note(s, f)))
                                        .font(Typo.label)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.7)
                                        .foregroundStyle(Palette.onPrimary)
                                        .frame(width: 42, height: 42)
                                        .background(Circle().fill(Palette.primary))
                                }
                            }
                            .frame(maxWidth: .infinity)
                            .frame(height: fretHeight)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Corda \(Guitar.strings - s), casa \(f)")
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
            }
        }
        .background { NeckDrawing(muted: shape.map { $0 == Guitar.muted }) }
    }
}

private struct NeckDrawing: View {
    let muted: [Bool]

    var body: some View {
        Canvas { ctx, size in
            let cell = (size.width - neckMargin) / CGFloat(Guitar.strings)
            let first = neckMargin + cell / 2
            let last = size.width - cell / 2
            let edge: CGFloat = 8
            func line(_ a: CGPoint, _ b: CGPoint, _ color: Color, _ width: CGFloat) {
                var p = Path()
                p.move(to: a)
                p.addLine(to: b)
                ctx.stroke(p, with: .color(color), lineWidth: width)
            }
            func inlay(_ x: CGFloat, _ y: CGFloat) {
                ctx.fill(Path(ellipseIn: CGRect(x: x - 7, y: y - 7, width: 14, height: 14)), with: .color(Palette.surface2))
            }
            ctx.fill(Path(CGRect(x: first - edge, y: 0, width: last - first + 2 * edge, height: size.height)), with: .color(Palette.surface))
            for f in 1...Guitar.frets {
                let y = CGFloat(f) * fretHeight
                line(CGPoint(x: first - edge, y: y), CGPoint(x: last + edge, y: y), Palette.faint, 1.5)
                let middle = (first + last) / 2
                if [3, 5, 7, 9, 15].contains(f) { inlay(middle, y - fretHeight / 2) }
                if f == 12 {
                    inlay(middle - cell, y - fretHeight / 2)
                    inlay(middle + cell, y - fretHeight / 2)
                }
            }
            for s in 0..<Guitar.strings {
                let x = first + CGFloat(s) * cell
                line(CGPoint(x: x, y: 0), CGPoint(x: x, y: size.height), muted[s] ? Palette.line : Palette.muted, 3 - CGFloat(s) * 0.38)
            }
            line(CGPoint(x: first - edge, y: 2), CGPoint(x: last + edge, y: 2), Palette.text, 5)
        }
    }
}
