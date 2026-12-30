import SwiftUI

enum Page: Hashable { case taste, hidden, artist(String) }

/// What Hum knows about the listener, and how to correct it.
struct TasteView: View {
    @Environment(Library.self) private var library
    @Environment(Updates.self) private var updates
    @State private var editing: SetupView.Step?
    @State private var isForgetting = false
    @State private var didForget = false

    var body: some View {
        @Bindable var library = library
        @Bindable var updates = updates
        let model = library.model, facts = model.facts, artists = model.artists, taste = library.taste
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                VStack(alignment: .leading, spacing: 12) {
                    Text("How much new music").font(.headline)
                    BalancePicker(balance: $library.taste.balance)
                }
                .padding(16).background(.white.opacity(0.07), in: .rect(cornerRadius: 26)).padding(.horizontal, 20)

                section("What Hum has learned") {
                    VStack(spacing: 0) {
                        if facts.isEmpty {
                            Text("Nothing yet. After a week or two of listening, what Hum notices appears here.")
                                .font(.subheadline).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading).padding(16)
                        }
                        ForEach(facts) { fact in
                            HStack(spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(fact.title).fontWeight(.semibold)
                                    Text(fact.detail).font(.footnote).foregroundStyle(.secondary)
                                }
                                Spacer(minLength: 0)
                                Button("Forget: \(fact.title)", systemImage: "xmark") { withAnimation { library.taste.forgotten[fact.id] = .now } }
                                    .labelStyle(.iconOnly).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary).frame(width: 44, height: 44).contentShape(.rect)
                            }
                            .padding(.leading, 16).padding(.trailing, 4).padding(.vertical, 9)
                            if fact.id != facts.last?.id { Rectangle().fill(.white.opacity(0.1)).frame(height: 0.5) }
                        }
                    }
                    .background(.white.opacity(0.07), in: .rect(cornerRadius: 22)).padding(.horizontal, 20)
                    if !facts.isEmpty { note("Wrong about something? Remove it and Hum forgets it.") }
                }

                section("Your artists", edit: .artists) {
                    if artists.isEmpty { note("Pick a few artists, or just start listening.") }
                    ScrollView(.horizontal) {
                        LazyHStack(alignment: .top, spacing: 14) {
                            ForEach(artists.prefix(20), id: \.name) { artist in
                                VStack(spacing: 2) {
                                    ArtistPhoto(name: artist.name).padding(8).frame(width: 92, height: 92)
                                        .overlay {
                                            Circle().inset(by: 2).stroke(.white.opacity(0.16), lineWidth: 4)
                                            Circle().inset(by: 2).trim(from: 0, to: artist.strength).stroke(.accent, style: StrokeStyle(lineWidth: 4, lineCap: .round)).rotationEffect(.degrees(-90))
                                        }
                                        .padding(.bottom, 6)
                                    Text(artist.name).font(.footnote.weight(.semibold)).lineLimit(1)
                                    Text(artist.isPicked ? "You picked" : "Learned").font(.caption).foregroundStyle(.secondary)
                                }
                                .frame(width: 92)
                                .accessibilityElement(children: .combine)
                                .accessibilityValue("\(Int(artist.strength * 100)) percent")
                            }
                        }
                    }
                    .scrollIndicators(.hidden).contentMargins(.horizontal, 20)
                    if !artists.isEmpty { note("A fuller ring means Hum suggests them more.") }
                }

                section("Languages", edit: .languages) { pills(taste.languages) }
                section("Themes", edit: .themes) { pills(taste.themes) }

                VStack(spacing: 0) {
                    NavigationLink(value: Page.hidden) {
                        HStack {
                            Label("Not for me", systemImage: "nosign").fontWeight(.semibold)
                            Spacer()
                            Text(hiddenCount(taste)).font(.subheadline).foregroundStyle(.secondary)
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                        }
                        .padding(.horizontal, 16).frame(minHeight: 58).contentShape(.rect)
                    }
                    Rectangle().fill(.white.opacity(0.1)).frame(height: 0.5)
                    Button { isForgetting = true } label: {
                        Text("Forget what Hum has learned").fontWeight(.semibold).foregroundStyle(.accent)
                            .frame(maxWidth: .infinity, minHeight: 58, alignment: .leading).padding(.horizontal, 16).contentShape(.rect)
                    }
                }
                .buttonStyle(.plain).background(.white.opacity(0.07), in: .rect(cornerRadius: 22)).padding(.horizontal, 20)

                VStack(alignment: .leading, spacing: 11) {
                    Toggle("Tell me about new versions", isOn: $updates.isOn).fontWeight(.semibold).tint(.accent)
                        .padding(.horizontal, 16).frame(minHeight: 58).background(.white.opacity(0.07), in: .rect(cornerRadius: 22)).padding(.horizontal, 20)
                    note("This is Hum \(Updates.current). It asks GitHub once a day.")
                }
            }
            // Keeps the last button clear of the tab bar and the mini player.
            .padding(.top, 14).padding(.bottom, 90)
        }
        .background(Color.ground)
        .navigationTitle("Your taste")
        .sheet(item: $editing) { SetupView(editing: $0) }
        // Not a confirmationDialog: at the end of a page it's easy to miss.
        .alert("Forget what Hum has learned?", isPresented: $isForgetting) {
            Button("Forget My Listening") { forget(picksToo: false) }
            Button("Start Over", role: .destructive) { forget(picksToo: true) }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Forget My Listening keeps your languages, artists and themes. Start Over clears those too and asks you again. Your songs and playlists stay either way.")
        }
        .overlay(alignment: .top) {
            if didForget {
                Label("Forgotten. Suggestions start fresh.", systemImage: "checkmark.circle.fill").font(.subheadline.weight(.semibold))
                    .padding(.horizontal, 18).frame(minHeight: 48).glassEffect(.regular, in: .capsule).padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .sensoryFeedback(.success, trigger: didForget) { _, now in now }
        .task(id: didForget) {
            guard didForget else { return }
            try? await Task.sleep(for: .seconds(3))
            withAnimation { didForget = false }
        }
    }

    private func forget(picksToo: Bool) {
        withAnimation {
            var taste = library.taste
            // What's marked "Not for me" was a decision, not something Hum learned.
            if picksToo { taste = Taste(hiddenArtists: taste.hiddenArtists, hiddenTracks: taste.hiddenTracks) }
            taste.forgotten = ["everything": .now]
            library.taste = taste
            didForget = !picksToo // Starting over opens the setup, which says enough.
        }
    }

    private func section(_ title: String, edit: SetupView.Step? = nil, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 11) {
            HStack {
                SectionTitle(title)
                if let edit { Button("Edit") { editing = edit }.font(.subheadline.weight(.semibold)).accessibilityLabel("Edit \(title.lowercased())") }
            }
            .padding(.horizontal, 20)
            content()
        }
    }

    private func note(_ text: String) -> some View { Text(text).font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 36) }

    @ViewBuilder private func pills(_ items: [String]) -> some View {
        if items.isEmpty { note("None picked.") } else {
            FlowLayout(spacing: 8) {
                ForEach(items, id: \.self) { Text($0).font(.subheadline.weight(.semibold)).padding(.horizontal, 15).frame(minHeight: 38).background(.white.opacity(0.1), in: .capsule) }
            }
            .padding(.horizontal, 20)
        }
    }

    private func hiddenCount(_ taste: Taste) -> String {
        let (a, s) = (taste.hiddenArtists.count, taste.hiddenTracks.count)
        let parts = [a > 0 ? "\(a) artist\(a == 1 ? "" : "s")" : nil, s > 0 ? "\(s) song\(s == 1 ? "" : "s")" : nil].compactMap(\.self)
        return parts.isEmpty ? "Nothing" : parts.joined(separator: ", ")
    }
}

struct HiddenView: View {
    @Environment(Library.self) private var library

    var body: some View {
        let taste = library.taste
        List {
            if !taste.hiddenArtists.isEmpty {
                Section("Artists") {
                    ForEach(taste.hiddenArtists, id: \.self) { name in
                        HStack(spacing: 12) {
                            ArtistPhoto(name: name).frame(width: 52, height: 52)
                            Text(name).fontWeight(.semibold)
                            Spacer()
                            Button("Allow") { library.taste.hiddenArtists.removeAll { $0 == name } }.buttonStyle(.bordered)
                        }
                    }
                }
            }
            if !taste.hiddenTracks.isEmpty {
                Section("Songs") {
                    ForEach(taste.hiddenTracks) { track in
                        HStack(spacing: 12) {
                            Artwork(track: track).frame(width: 52)
                            VStack(alignment: .leading) { Text(track.name).fontWeight(.semibold); Text(track.by).font(.footnote).foregroundStyle(.secondary) }.lineLimit(1)
                            Spacer()
                            Button("Allow") { library.taste.hiddenTracks.removeAll { $0.id == track.id } }.buttonStyle(.bordered)
                        }
                    }
                }
            }
        }
        .listStyle(.plain).scrollContentBackground(.hidden).background(Color.ground)
        .overlay {
            if taste.hiddenArtists.isEmpty, taste.hiddenTracks.isEmpty {
                ContentUnavailableView("Nothing hidden", systemImage: "nosign", description: Text("Use ••• on a song and choose Not for Me to hide it or its artist."))
            }
        }
        .navigationTitle("Not for me").navigationBarTitleDisplayMode(.inline)
    }
}
