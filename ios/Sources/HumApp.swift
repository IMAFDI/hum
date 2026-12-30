import SwiftUI

@main
struct HumApp: App {
    @State private var library: Library
    @State private var player: Player
    @State private var recommender: Recommender
    @State private var updates = Updates()
    @State private var showsSplash = true
    @Environment(\.scenePhase) private var scenePhase

    init() {
        let library = Library()
        _library = State(initialValue: library)
        let player = Player(library: library), recommender = Recommender(library: library)
        player.continuation = { track, queue in await recommender.continuation(of: track, avoiding: queue) }
        (_player, _recommender) = (State(initialValue: player), State(initialValue: recommender))
    }

    var body: some Scene {
        WindowGroup {
            RootView(asksTaste: !showsSplash)
                .overlay { if showsSplash { Splash { showsSplash = false } } }
                .environment(library)
                .environment(player)
                .environment(recommender)
                .environment(updates)
                .tint(.accent)
                .preferredColorScheme(.dark)
                .task(id: scenePhase) { if scenePhase == .active { await updates.check() } }
        }
    }
}

extension ShapeStyle where Self == Color {
    static var accent: Color { Color(red: 1, green: 0.45, blue: 0.32) }
    static var surface: Color { Color(white: 0.13) }
    static var ground: Color { Color(red: 0.047, green: 0.043, blue: 0.059) }
}

struct RootView: View {
    enum Section { case home, explore, library }

    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    /// The setup waits for the opening animation.
    var asksTaste = true
    @State private var section = Section.home
    @State private var showsPlayer = false

    var body: some View {
        TabView(selection: $section) {
            Tab("Home", systemImage: "house.fill", value: .home) { page { HomeView { section = .library } } }
            Tab("Explore", systemImage: "magnifyingglass", value: .explore) { page { ExploreView() } }
            Tab("Library", systemImage: "books.vertical.fill", value: .library) { page { LibraryView() } }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory(isEnabled: player.current != nil) { MiniPlayer { showsPlayer = true } }
        .sheet(isPresented: $showsPlayer) { NowPlayingView() }
        // The player is a sheet of its own and shows this itself.
        .sheet(item: Binding { showsPlayer ? nil : player.fixing } set: { player.fixing = $0 }) { WrongSongView(track: $0) }
        .modifier(EditsNames(isActive: !showsPlayer))
        .fullScreenCover(isPresented: .constant(asksTaste && !library.taste.isSetUp)) { SetupView() }
        .alert("Library not saved", isPresented: .constant(library.saveError != nil)) {} message: {
            Text(library.saveError ?? "")
        }
    }

    private func page(@ViewBuilder _ content: () -> some View) -> some View {
        Stack(root: content().background(.ground))
    }
}

/// Its path can also be reached by buttons inside a list. See ShelfLink.
private struct Stack<Root: View>: View {
    let root: Root
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            root
                .navigationDestination(for: TrackSource.self) { TracksPage(source: $0) }
                .navigationDestination(for: Page.self) { page in
                    switch page { case .taste: TasteView(); case .hidden: HiddenView(); case .artist(let name): ArtistPage(name: name) }
                }
        }
        .environment(\.openPage) { path.append($0) }
    }
}
