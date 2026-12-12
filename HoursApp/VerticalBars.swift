import SwiftUI
import UIKit

/// Where bars may run down the side of the screen, as iPhone Duo's do when it
/// is closed: on an iPhone, and nowhere an iPhone or iPad app runs on a Mac or
/// on Apple Vision Pro. Those run the app on their own SwiftUI, which has no
/// bars down the side, and visionOS and macOS lack
/// `ToolbarItemAxisBehavior.verticalPreferred` (unavailable there), so that
/// asking for it, once they pass iOS 27.1's availability check, would call a
/// symbol the system does not have and end the app as Home first draws.
enum VerticalBars {
    static let arePossible: Bool = {
        guard UIDevice.current.userInterfaceIdiom == .phone else {
            return false
        }
        let process = ProcessInfo.processInfo
        if process.isiOSAppOnMac || process.isMacCatalystApp {
            return false
        }
        if #available(iOS 26.1, *), process.isiOSAppOnVision {
            return false
        }
        return true
    }()
}

extension ToolbarContent {
    /// Lets an item of the app's own drawing stand in a bar that runs down
    /// the side of the screen, where iPhone Duo sets its bars: its symbol
    /// fits the bar's width. Elsewhere nothing changes.
    ///
    /// The device check shares the availability condition. Only that branch
    /// names iOS 27.1's types, so they are never made where the check fails;
    /// within a nested condition they would be.
    @ToolbarContentBuilder
    func standsInVerticalBars() -> some ToolbarContent {
        if #available(iOS 27.1, *), VerticalBars.arePossible {
            axisBehavior(.verticalPreferred)
        } else {
            self
        }
    }
}

/// The buttons of one toolbar item: side by side in a bar across the top of
/// the screen, and one above the other in a bar down its side, as iPhone
/// Duo's.
struct ToolbarButtonStack<Content: View>: View {
    var spacing: CGFloat = 2
    @ViewBuilder let content: Content

    var body: some View {
        if #available(iOS 27.1, *), VerticalBars.arePossible {
            VerticalBarAwareStack(spacing: spacing, content: content)
        } else {
            HStack(spacing: spacing) { content }
        }
    }
}

@available(iOS 27.1, *)
private struct VerticalBarAwareStack<Content: View>: View {
    @Environment(\.toolbarVerticalEdge) private var verticalEdge
    let spacing: CGFloat
    let content: Content

    var body: some View {
        let layout = verticalEdge == nil
            ? AnyLayout(HStackLayout(spacing: spacing))
            : AnyLayout(VStackLayout(spacing: spacing))
        layout { content }
    }
}
