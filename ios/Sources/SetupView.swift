import SwiftUI

/// Three quick questions on the first start. The taste page opens single steps of it to edit.
struct SetupView: View {
    enum Step: Int, Identifiable, CaseIterable { case languages, artists, themes; var id: Int { rawValue } }

    @Environment(Library.self) private var library
    @Environment(\.dismiss) private var dismiss
    /// Set when only this step is being edited.
    var editing: Step?
    @State private var step = Step.languages
    @State private var draft = Taste()
    @State private var isMoving = false

    var body: some View {
        VStack(spacing: 0) {
            topBar.padding(.horizontal, 20).padding(.top, editing == nil ? 4 : 16)
            Group {
                switch step {
                case .languages: LanguageStep(chosen: $draft.languages, move: editing == nil ? { isMoving = true } : nil)
                case .artists: ArtistStep(chosen: $draft.artists, languages: draft.languages)
                case .themes: ThemeStep(draft: $draft)
                }
            }
            .transition(.opacity)
            .safeAreaInset(edge: .bottom, spacing: 0) { nextButton }
        }
        .background(Color.ground)
        .onAppear {
            draft = library.taste
            if let editing { step = editing }
            // People who already use Hum start with the artists they play.
            if !draft.isSetUp, draft.artists.isEmpty, draft.forgotten.isEmpty { draft.artists = library.topArtists.prefix(3).map(\.name) }
        }
        .sheet(isPresented: $isMoving) {
            // The artists found in the Spotify history are picked already.
            for name in library.taste.artists where !draft.artists.contains(name) { draft.artists.append(name) }
        } content: { MoveView() }
        .interactiveDismissDisabled(editing == nil)
    }

    private var topBar: some View {
        HStack(spacing: 14) {
            if editing != nil {
                Button("Cancel") { dismiss() }
                Spacer()
            } else {
                Group {
                    if step == .languages {
                        HumMark().stroke(.accent, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round)).frame(width: 48, height: 48).accessibilityLabel("Hum")
                    } else {
                        Button { move(-1) } label: { Image(systemName: "chevron.left").font(.title3.weight(.semibold)).frame(width: 44, height: 44, alignment: .leading).contentShape(.rect) }
                            .buttonStyle(.plain).accessibilityLabel("Back")
                    }
                }
                .frame(width: 48, alignment: .leading)
                HStack(spacing: 6) {
                    ForEach(Step.allCases) { s in Capsule().fill(s.rawValue <= step.rawValue ? AnyShapeStyle(.accent) : AnyShapeStyle(.white.opacity(0.18))).frame(height: 4) }
                }
                .accessibilityElement().accessibilityLabel("Step \(step.rawValue + 1) of 3")
                Button("Skip") { skip() }.foregroundStyle(.secondary).fontWeight(.semibold).frame(minWidth: 44, minHeight: 44)
            }
        }
        .frame(height: 48)
    }

    private var nextButton: some View {
        let missing = step == .artists && editing == nil ? 3 - draft.artists.count : 0
        return Button {
            if editing != nil { library.taste = draft; dismiss() } else { move(1) }
        } label: {
            Text(missing > 0 ? "Pick \(missing) more" : editing != nil ? "Save" : step == .themes ? "Start listening" : step == .artists ? "Next, \(draft.artists.count) picked" : "Next")
                .font(.headline).frame(maxWidth: 500, minHeight: 56)
                .background(missing > 0 ? AnyShapeStyle(Color(white: 0.21)) : AnyShapeStyle(.white), in: .capsule)
                .foregroundStyle(missing > 0 ? Color(white: 0.8) : .black)
        }
        .buttonStyle(.plain).disabled(missing > 0)
        .frame(maxWidth: .infinity).padding(.horizontal, 20).padding(.top, 28).padding(.bottom, 8)
        .background { LinearGradient(stops: [.init(color: .ground.opacity(0), location: 0), .init(color: .ground, location: 0.35)], startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
    }

    private func move(_ by: Int) {
        guard let next = Step(rawValue: step.rawValue + by) else { return finish() }
        withAnimation(.easeInOut(duration: 0.2)) { step = next }
    }

    /// Leaves this question as it was and goes on.
    private func skip() {
        switch step {
        case .languages: draft.languages = library.taste.languages
        case .artists: draft.artists = library.taste.artists
        case .themes: (draft.themes, draft.balance) = (library.taste.themes, library.taste.balance)
        }
        move(1)
    }

    private func finish() {
        draft.isSetUp = true
        library.taste = draft
        dismiss()
    }
}

private struct StepTitle: View {
    let title: String, note: String
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(.largeTitle.bold()).minimumScaleFactor(0.8).accessibilityAddTraits(.isHeader)
            Text(note).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct Tick: View {
    var body: some View {
        Image(systemName: "checkmark").font(.caption.bold()).foregroundStyle(.black).frame(width: 26, height: 26).background(.white, in: .circle)
    }
}

private extension Color {
    static func rgb(_ hex: UInt32) -> Color { Color(red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) }
}

private extension Array where Element: Equatable {
    mutating func toggle(_ item: Element) { if let i = firstIndex(of: item) { remove(at: i) } else { append(item) } }
}

private struct LanguageStep: View {
    @Binding var chosen: [String]
    let move: (() -> Void)?
    private let colors: [Color] = [.rgb(0xb5305c), .rgb(0xa85a10), .rgb(0x2c5aa8), .rgb(0x1b7a64), .rgb(0x7a3fa0), .rgb(0xb23a26), .rgb(0x2b6c8c), .rgb(0x7d6212)]

    var body: some View {
        ScrollView {
            StepTitle(title: "What do you listen in?", note: "Pick as many as you like.").padding(.bottom, 16)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
                ForEach(Array(ArtistGuide.languages.enumerated()), id: \.element.name) { i, language in
                    let isOn = chosen.contains(language.name)
                    Button { chosen.toggle(language.name) } label: {
                        VStack(alignment: .leading) {
                            HStack(alignment: .top) {
                                Text(language.native).font(.title.bold())
                                Spacer()
                                if isOn { Tick() }
                            }
                            Spacer()
                            Text(language.name).font(.subheadline.weight(.semibold)).foregroundStyle(isOn ? .white : .secondary)
                        }
                        .padding(15).frame(height: 108).background(isOn ? colors[i] : .white.opacity(0.08), in: .rect(cornerRadius: 22)).contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.name).accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            if let move {
                Button("Coming from Spotify? Bring your music", action: move).font(.subheadline.weight(.semibold)).frame(minHeight: 44).padding(.top, 10)
            }
        }
        .contentMargins(.horizontal, 20).contentMargins(.vertical, 14)
        .sensoryFeedback(.selection, trigger: chosen)
    }
}

private struct ArtistStep: View {
    @Environment(Library.self) private var library
    @Binding var chosen: [String]
    let languages: [String]
    @State private var shown: [String] = []
    @State private var because: [String: String] = [:]
    @State private var query = ""
    @State private var found: [String] = []

    var body: some View {
        let played = Set(library.topArtists.map(\.name)), names = query.isEmpty ? shown : found
        ScrollView {
            StepTitle(title: "Who do you love?", note: "Pick three or more. Similar ones will appear.")
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass")
                TextField("Search artists", text: $query).autocorrectionDisabled().submitLabel(.search)
                if !query.isEmpty { Button("Clear", systemImage: "xmark.circle.fill") { query = "" }.labelStyle(.iconOnly).foregroundStyle(.secondary) }
            }
            .padding(.horizontal, 16).frame(minHeight: 48).background(.white.opacity(0.11), in: .capsule).padding(.top, 8).padding(.bottom, 14)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 12, alignment: .top)], spacing: 18) {
                ForEach(names, id: \.self) { name in
                    let isOn = chosen.contains(name)
                    Button { pick(name) } label: {
                        VStack(spacing: 2) {
                            ArtistPhoto(name: name).padding(5).frame(width: 102, height: 102)
                                .overlay { if isOn { Circle().strokeBorder(.accent, lineWidth: 3) } }
                                .overlay(alignment: .bottomTrailing) { if isOn { Tick().padding(3).background(.ground, in: .circle) } }
                                .padding(.bottom, 6)
                            Text(name).font(.subheadline.weight(.semibold)).multilineTextAlignment(.center).lineLimit(2)
                            if let note = played.contains(name) ? "You play them" : because[name].map({ "Like \($0)" }) {
                                Text(note).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity).contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(name).accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            .animation(.snappy, value: shown)
            if !query.isEmpty, found.isEmpty { Text("No artist found. Check the spelling.").foregroundStyle(.secondary).padding(.top, 20) }
        }
        .contentMargins(.horizontal, 20).contentMargins(.vertical, 14)
        .scrollDismissesKeyboard(.immediately)
        .sensoryFeedback(.selection, trigger: chosen)
        .onAppear {
            guard shown.isEmpty else { return }
            shown = chosen
            for name in library.topArtists.prefix(6).map(\.name) + ArtistGuide.start(for: languages) where !shown.contains(where: { Taste.key($0) == Taste.key(name) }) { shown.append(name) }
        }
        .task(id: query) {
            guard !query.isEmpty else { return }
            found = ArtistGuide.matching(query)
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled, query.count > 2, let channels = try? await YouTubeAPI.channels(query), !Task.isCancelled else { return }
            for channel in channels where channel.isArtist && !found.contains(where: { Taste.key($0) == Taste.key(channel.name) }) { found.append(channel.name) }
        }
    }

    private func pick(_ name: String) {
        chosen.toggle(name)
        guard chosen.contains(name) else { return }
        if !shown.contains(name) { shown.insert(name, at: 0) }
        let new = ArtistGuide.similar(to: name, excluding: shown), place = shown.firstIndex(of: name)! + 1
        shown.insert(contentsOf: new, at: place)
        for artist in new { because[artist] = name }
        query = ""
    }
}

private struct ThemeStep: View {
    @Binding var draft: Taste
    private let themes: [(String, Color)] = [("Romantic", .rgb(0xb5305c)), ("Party", .rgb(0xb23a26)), ("Sad", .rgb(0x2c5aa8)), ("Lofi", .rgb(0x5a4bb0)), ("Workout", .rgb(0xa85a10)),
                                             ("Sufi", .rgb(0x1b7a64)), ("Devotional", .rgb(0x7d6212)), ("90s", .rgb(0x7a3fa0)), ("Indie", .rgb(0x2b6c8c)), ("Podcasts", .rgb(0x8c4a2f))]

    var body: some View {
        ScrollView {
            StepTitle(title: "What are you into?", note: "A starting point. Hum learns the rest.").padding(.bottom, 16)
            FlowLayout {
                ForEach(themes, id: \.0) { theme, color in
                    let isOn = draft.themes.contains(theme)
                    Button(theme) { draft.themes.toggle(theme) }
                        .buttonStyle(.plain).font(.headline).padding(.horizontal, 19).frame(minHeight: 50)
                        .background(isOn ? color : .white.opacity(0.1), in: .capsule).foregroundStyle(.white)
                        .accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            SectionTitle("How much new music?").padding(.top, 34).padding(.bottom, 10)
            BalancePicker(balance: $draft.balance)
        }
        .contentMargins(.horizontal, 20).contentMargins(.vertical, 14)
        .sensoryFeedback(.selection, trigger: draft)
    }
}

/// Ten blocks: filled ones are songs you know, outlined ones are new.
struct BalancePicker: View {
    @Binding var balance: Taste.Balance

    var body: some View {
        VStack(spacing: 9) {
            HStack(spacing: 5) {
                ForEach(0..<10, id: \.self) { i in
                    let isKnown = i < balance.known
                    RoundedRectangle(cornerRadius: 8).fill(isKnown ? AnyShapeStyle(.accent) : AnyShapeStyle(.clear))
                        .strokeBorder(.white.opacity(isKnown ? 0 : 0.9), lineWidth: 2).frame(height: 26)
                }
            }
            .animation(.snappy, value: balance)
            HStack {
                Text("\(balance.known) you know").foregroundStyle(.accent)
                Spacer()
                Text("\(10 - balance.known) new")
            }
            .font(.subheadline.weight(.semibold))
            Picker("How much new music", selection: $balance) {
                Text("Familiar").tag(Taste.Balance.familiar)
                Text("A mix").tag(Taste.Balance.mix)
                Text("New").tag(Taste.Balance.new)
            }
            .pickerStyle(.segmented).controlSize(.large)
        }
    }
}

/// Lays views out in rows, like words in a sentence.
struct FlowLayout: Layout {
    var spacing: CGFloat = 10

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 350
        return CGSize(width: width, height: places(width, subviews).height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, point) in zip(subviews, places(bounds.width, subviews).points) { view.place(at: CGPoint(x: bounds.minX + point.x, y: bounds.minY + point.y), proposal: .unspecified) }
    }

    private func places(_ width: CGFloat, _ views: Subviews) -> (points: [CGPoint], height: CGFloat) {
        var points: [CGPoint] = [], x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for size in views.map({ $0.sizeThatFits(.unspecified) }) {
            if x > 0, x + size.width > width { (x, y, row) = (0, y + row + spacing, 0) }
            points.append(CGPoint(x: x, y: y))
            (x, row) = (x + size.width + spacing, max(row, size.height))
        }
        return (points, y + row)
    }
}
