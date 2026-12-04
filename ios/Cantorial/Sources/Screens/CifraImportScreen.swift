import CantorialCore
import SwiftUI

/// Imports chord sheets from files (.txt and ChordPro), from pasted text or from a file opened
/// with the app. Each sheet found can be checked and completed before saving; only the lyrics
/// and the artist are required.
struct CifraImportScreen: View {
    let sharedText: String?
    let sharedName: String?
    @Environment(Nav.self) var nav
    @State var drafts: [CifraImport.Draft] = []
    @State var pasting = false
    @State var pasted = ""
    @State var message: String?
    @State var picking = false
    @State var started = false

    var body: some View {
        let waiting = drafts.filter { !$0.ready }.count
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text("Arquivos de texto (.txt) com os acordes acima da letra, como nos sites de cifras, ou arquivos ChordPro (.cho, .chopro, .pro). Linhas como \"Título:\", \"Artista:\", \"Capotraste: 2ª casa\" e \"Tom: G\" são reconhecidas. No app Arquivos, também dá para abrir uma cifra com o Cantorial.")
                        .font(Typo.small)
                        .foregroundStyle(Palette.muted)
                    HStack(spacing: 10) {
                        PillButton("Escolher arquivos", icon: "doc", primary: drafts.isEmpty) { picking = true }
                        PillButton("Colar texto", primary: false) { pasting.toggle() }
                    }
                    .padding(.top, 12)
                    if pasting {
                        TextEditor(text: $pasted)
                            .font(.system(size: 13, design: .monospaced))
                            .autocorrectionDisabled()
                            .textInputAutocapitalization(.never)
                            .scrollContentBackground(.hidden)
                            .frame(minHeight: 180)
                            .padding(10)
                            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .padding(.top, 10)
                        PillButton("Ler o texto", enabled: !pasted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty) {
                            add(pasted, nil)
                            if message == nil {
                                pasted = ""
                                pasting = false
                            }
                        }
                        .padding(.top, 8)
                    }
                    if let message {
                        Text(message).font(Typo.small).foregroundStyle(Palette.bad).padding(.top, 10)
                    }
                    if !drafts.isEmpty {
                        SectionTitle(drafts.count == 1 ? "Cifra encontrada" : "\(drafts.count) cifras encontradas")
                    }
                    ForEach($drafts) { $draft in
                        DraftCard(draft: $draft) { drafts.removeAll { $0.id == draft.id } }
                            .padding(.bottom, 12)
                    }
                }
                .padding(.bottom, 16)
            }
            if !drafts.isEmpty && waiting > 0 {
                Text(waiting == 1 ? "Complete a cifra marcada para importar." : "Complete as \(waiting) cifras marcadas para importar.")
                    .font(Typo.small)
                    .foregroundStyle(Palette.bad)
                    .padding(.top, 6)
            }
            PillButton(drafts.count <= 1 ? "Importar cifra" : "Importar \(drafts.count) cifras", icon: "square.and.arrow.down", enabled: !drafts.isEmpty && waiting == 0) { save() }
                .padding(.vertical, 12)
        }
        .padding(.horizontal, screenPadding)
        .navigationTitle("Importar cifras")
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $picking, allowedContentTypes: SheetFiles.types, allowsMultipleSelection: true) { result in
            guard case let .success(urls) = result else { return }
            var unreadable: [String] = []
            for url in urls {
                if let file = SheetFiles.read(url) { add(file.text, file.name) } else { unreadable.append(url.lastPathComponent) }
            }
            if !unreadable.isEmpty { message = "Não consegui ler: " + unreadable.joined(separator: ", ") }
        }
        .onAppear {
            if !started, let sharedText {
                add(sharedText, sharedName)
            }
            started = true
        }
    }

    private func add(_ text: String, _ name: String?) {
        let found = CifraImport.parse(text, fileName: name)
        if found.isEmpty {
            message = "Não encontrei uma cifra" + (name.map { " em \"\($0)\"" } ?? " no texto") + "."
        } else {
            drafts += found
            message = nil
        }
    }

    private func save() {
        let now = Date()
        let list = drafts.enumerated().map { i, d in
            let title = d.title.trimmingCharacters(in: .whitespaces)
            return Cifra(
                id: UUID().uuidString,
                title: title.isEmpty ? "Sem título" : title,
                artist: d.artist.trimmingCharacters(in: .whitespaces),
                text: d.text,
                createdAt: now.addingTimeInterval(-Double(i) / 1000),
                capo: d.capo
            )
        }
        SheetStore.shared.addAll(list)
        if list.count == 1 { nav.replace(.cifraView(list[0].id, nil, 0)) } else { nav.pop() }
    }
}

/// One imported sheet: title, artist and capo can be completed; a preview shows the start.
private struct DraftCard: View {
    @Binding var draft: CifraImport.Draft
    let onRemove: () -> Void

    var body: some View {
        let key = Chords.keyOf(draft.text)
        let chords = Chords.chords(draft.text).count
        let lines = draft.text.components(separatedBy: "\n")
        let problems = draft.problems
        Panel {
            HStack {
                Text([key.map { "Tom " + Chords.keyName($0) }, chords == 0 ? "sem acordes" : "\(chords) acordes", "\(lines.count) linhas"].compactMap { $0 }.joined(separator: " · "))
                    .font(Typo.small)
                    .foregroundStyle(Palette.muted)
                Spacer()
                IconButton(icon: "xmark", label: "Descartar", tint: Palette.muted, action: onRemove)
            }
            VStack(spacing: 6) {
                TextField("Título (opcional)", text: $draft.title)
                    .font(Typo.body)
                    .padding(12)
                    .background(Palette.surface2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                TextField("Artista *", text: $draft.artist)
                    .font(Typo.body)
                    .padding(12)
                    .background(Palette.surface2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(draft.artist.trimmingCharacters(in: .whitespaces).isEmpty ? Palette.bad : Color.clear, lineWidth: 1)
                    )
            }
            CapoStepper(capo: $draft.capo)
            Text(lines.prefix(8).joined(separator: "\n") + (lines.count > 8 ? "\n…" : ""))
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(Palette.text)
                .lineLimit(9)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .clipped()
                .padding(.top, 6)
            if !problems.isEmpty {
                Text(problems.joined(separator: " · ")).font(Typo.label).foregroundStyle(Palette.bad).padding(.top, 8)
            }
        }
    }
}
