import HoursCore
import OSLog
import SwiftUI
import WidgetKit

// The entry and its provider hold no main-actor state. WidgetKit's provider
// protocol is not main-actor isolated, so a main-actor provider would carry
// a run-time check that ends the widget if WidgetKit ever calls it from
// another thread.
private nonisolated struct HoursEntry: TimelineEntry {
    let date: Date
    let appearanceMode: String
    let liturgicalDay: HoursLiturgicalDaySummary?

    var hour: OfficeHour {
        OfficeHour.current(at: date)
    }

    static let previewLiturgicalDay = HoursLiturgicalDaySummary(
        date: LocalDay(year: 2026, month: 8, day: 6),
        titleLatin: "In Transfiguratione Domini Nostri Jesu Christi",
        rank: .secondClass
    )
}

private nonisolated struct HoursTimelineProvider: TimelineProvider {
    private static let logger = Logger(
        subsystem: "com.matthewmccarty.hours.widgets",
        category: "CalendarSnapshot"
    )

    func placeholder(in context: Context) -> HoursEntry {
        HoursEntry(
            date: Date(),
            appearanceMode:
                HoursSharedPreferences.defaultAppearanceMode,
            liturgicalDay: HoursEntry.previewLiturgicalDay
        )
    }

    func getSnapshot(
        in context: Context,
        completion: @escaping (HoursEntry) -> Void
    ) {
        if context.isPreview {
            completion(
                HoursEntry(
                    date: Date(),
                    appearanceMode:
                        HoursSharedPreferences.defaultAppearanceMode,
                    liturgicalDay: HoursEntry.previewLiturgicalDay
                )
            )
            return
        }

        completion(entry(at: Date()))
    }

    func getTimeline(
        in context: Context,
        completion: @escaping (Timeline<HoursEntry>) -> Void
    ) {
        let now = Date()
        let calendarSnapshot = Self.loadCalendarSnapshot()
        // WidgetKit draws a timeline's entries together, each with its own
        // wheel of some 2 MB: a day's eight Hours, drawn after an install,
        // passed the 30 MB iOS allows a widget. The next three suffice, and
        // the timeline is renewed when the last of them begins.
        let transitionDates = Self.transitionDates(
            after: now,
            calendar: .autoupdatingCurrent
        ).prefix(3)
        let entries = ([now] + transitionDates).map {
            entry(at: $0, calendarSnapshot: calendarSnapshot)
        }
        let officeDay = LocalDay.currentOfficeDay(at: now)
        let retryDate =
            HoursLiturgicalCalendarRefreshSchedule.retryDate(
                for: calendarSnapshot,
                officeDay: officeDay,
                now: now
            )
        let policy: TimelineReloadPolicy = retryDate.map {
            .after($0)
        } ?? .atEnd
        completion(Timeline(entries: entries, policy: policy))
    }

    private func entry(at date: Date) -> HoursEntry {
        entry(
            at: date,
            calendarSnapshot: Self.loadCalendarSnapshot()
        )
    }

    private static func loadCalendarSnapshot()
        -> HoursLiturgicalCalendarSnapshot? {
        do {
            return try HoursLiturgicalCalendarSnapshotStore.shared.load(
                expectedTradition: HoursSharedPreferences.officeTradition
            )
        } catch {
            let message = error.localizedDescription
            logger.error(
                "Unable to load calendar snapshot: \(message, privacy: .public)"
            )
            return nil
        }
    }

    private func entry(
        at date: Date,
        calendarSnapshot: HoursLiturgicalCalendarSnapshot?
    ) -> HoursEntry {
        let officeDay = LocalDay.currentOfficeDay(at: date)
        return HoursEntry(
            date: date,
            appearanceMode:
                HoursSharedPreferences.appearanceModeRawValue,
            liturgicalDay: calendarSnapshot?.day(on: officeDay)
        )
    }

    static func transitionDates(
        after date: Date,
        calendar: Calendar
    ) -> [Date] {
        let transitionHours = [0, 4, 6, 8, 10, 13, 16, 20]
        let searchEnd =
            calendar.date(byAdding: .day, value: 2, to: date)
                ?? date.addingTimeInterval(48 * 60 * 60)

        return transitionHours.compactMap { hour in
            calendar.nextDate(
                after: date,
                matching: DateComponents(
                    hour: hour,
                    minute: 0,
                    second: 0
                ),
                matchingPolicy: .nextTime
            )
        }
        .filter { $0 <= searchEnd }
        .sorted()
    }
}

private struct HoursWidgetView: View {
    let entry: HoursEntry

    @Environment(\.colorScheme) private var systemColorScheme
    @Environment(\.widgetFamily) private var family
    @Environment(\.redactionReasons) private var redactionReasons

    var body: some View {
        Group {
            switch family {
            case .systemMedium:
                mediumLayout
            default:
                smallLayout
            }
        }
        .foregroundStyle(palette.foreground)
        .environment(\.colorScheme, effectiveColorScheme)
        .containerBackground(for: .widget) {
            palette.background
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            accessibilityLabel
        )
        .accessibilityValue(entry.hour.customaryTimeRange)
    }

    private var smallLayout: some View {
        GeometryReader { proxy in
            let diameter = proxy.size.width * 1.37
            let wheelTop = proxy.size.height + 10 - diameter / 2

            ZStack {
                CanonicalHourWidgetWheel(
                    selectedHour: entry.hour,
                    palette: palette,
                    usesMediumLabelRing: true
                )
                .frame(width: diameter, height: diameter)
                .position(
                    x: proxy.size.width / 2,
                    y: proxy.size.height + 10
                )

                liturgicalHeader(
                    titleSize: 13,
                    rankSize: 10,
                    availableHeight: wheelTop,
                    horizontalPadding: 8
                )
                .frame(maxHeight: .infinity, alignment: .top)
            }
        }
    }

    private var mediumLayout: some View {
        GeometryReader { proxy in
            let diameter = min(
                proxy.size.width * 1.02,
                proxy.size.height * 2
            )
            let wheelCenter =
                proxy.size.height / 2 + diameter * 0.46
            let wheelTop = wheelCenter - diameter / 2

            ZStack {
                CanonicalHourWidgetWheel(
                    selectedHour: entry.hour,
                    palette: palette,
                    usesMediumLabelRing: true
                )
                .frame(width: diameter, height: diameter)
                .position(
                    x: proxy.size.width / 2,
                    y: wheelCenter
                )

                liturgicalHeader(
                    titleSize: 16,
                    rankSize: 11,
                    availableHeight: wheelTop,
                    horizontalPadding: 18
                )
                .frame(maxHeight: .infinity, alignment: .top)
            }
        }
    }

    private func liturgicalHeader(
        titleSize: CGFloat,
        rankSize: CGFloat,
        availableHeight: CGFloat,
        horizontalPadding: CGFloat
    ) -> some View {
        VStack(spacing: 1) {
            if let rank = entry.liturgicalDay?.rankLabel {
                Text(rank)
                    .font(.system(size: rankSize, design: .serif))
                    .foregroundStyle(palette.accent)
                    .lineLimit(1)
            }

            if let title = entry.liturgicalDay?.titleLatin {
                Text(ObservanceTitle.latin(title))
                    .font(.system(size: titleSize, design: .serif))
                    .multilineTextAlignment(.center)
                    .lineSpacing(-1)
                    .lineLimit(2)
                    .minimumScaleFactor(0.72)
            }
        }
        .padding(.horizontal, horizontalPadding)
        .frame(maxWidth: .infinity)
        .frame(height: max(0, availableHeight), alignment: .center)
    }

    private var accessibilityLabel: String {
        let liturgicalDay = redactionReasons.contains(.placeholder)
            ? nil
            : entry.liturgicalDay
        return [
            liturgicalDay?.rankLabel,
            liturgicalDay.map { ObservanceTitle.latin($0.titleLatin) },
            "Current canonical hour, \(entry.hour.englishTitle)",
        ]
        .compactMap { $0 }
        .joined(separator: ", ")
    }

    private var effectiveColorScheme: ColorScheme {
        guard entry.appearanceMode != "system" else {
            return systemColorScheme
        }

        switch entry.hour {
        case .matins, .compline:
            return .dark
        default:
            return .light
        }
    }

    private var palette: WidgetPalette {
        WidgetPalette(colorScheme: effectiveColorScheme)
    }
}

private struct WidgetPalette: Equatable {
    let isDark: Bool
    let background: Color
    let foreground: Color
    let secondary: Color
    let accent: Color

    init(colorScheme: ColorScheme) {
        isDark = colorScheme == .dark
        // Match the current-hour lettering in the pre-rendered wheel assets.
        accent = Color(.sRGB, red: 173 / 255, green: 31 / 255, blue: 23 / 255)

        if colorScheme == .dark {
            background = .black
            foreground = Color(
                red: 0.85,
                green: 0.84,
                blue: 0.82
            )
            secondary = foreground.opacity(0.68)
        } else {
            background = .white
            foreground = Color(white: 0.06)
            secondary = foreground.opacity(0.62)
        }
    }
}

private struct CanonicalHourWidgetWheel: View {
    let selectedHour: OfficeHour
    let palette: WidgetPalette
    let usesMediumLabelRing: Bool

    var body: some View {
        // Pre-rendered from the app's approved tapestry by Tools/WidgetArtwork.
        // Keeping one image per state avoids runtime drawing in WidgetKit.
        Image(assetName)
            .resizable()
            .interpolation(.high)
            .antialiased(true)
            .widgetAccentedRenderingMode(.desaturated)
            .scaledToFit()
            // Only the wheel opts out: a placeholder's sample feast must stay redacted.
            .unredacted()
            .accessibilityHidden(true)
    }

    private var assetName: String {
        let hourName =
            selectedHour.rawValue.prefix(1).uppercased()
            + String(selectedHour.rawValue.dropFirst())
        return "WidgetWheel\(hourName)"
            + (usesMediumLabelRing ? "Medium" : "")
            + (palette.isDark ? "Dark" : "Light")
    }
}

struct HoursWidget: Widget {
    let kind = "HoursCurrentCanonicalHourV9"

    var body: some WidgetConfiguration {
        StaticConfiguration(
            kind: kind,
            provider: HoursTimelineProvider()
        ) { entry in
            HoursWidgetView(entry: entry)
        }
        .configurationDisplayName("Current Hour")
        .description(
            "Shows the current feast or feria and canonical hour."
        )
        .supportedFamilies([.systemSmall, .systemMedium])
        .contentMarginsDisabled()
    }
}

@main
struct HoursWidgetsBundle: WidgetBundle {
    var body: some Widget {
        HoursWidget()
    }
}

#Preview(
    "Small — Compline",
    as: .systemSmall
) {
    HoursWidget()
} timeline: {
    HoursEntry(
        date: Date(
            timeIntervalSince1970: 1_785_290_400
        ),
        appearanceMode: "dynamic",
        liturgicalDay: HoursEntry.previewLiturgicalDay
    )
}

#Preview(
    "Medium — Sext",
    as: .systemMedium
) {
    HoursWidget()
} timeline: {
    HoursEntry(
        date: Date(
            timeIntervalSince1970: 1_785_254_400
        ),
        appearanceMode: "dynamic",
        liturgicalDay: HoursEntry.previewLiturgicalDay
    )
}
