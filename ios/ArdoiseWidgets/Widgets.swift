import WidgetKit
import SwiftUI
import ActivityKit

@main
struct ArdoiseWidgetBundle: WidgetBundle {
    var body: some Widget {
        LessonWidget()
        SummaryWidget()
        LessonLiveActivity()
    }
}

// MARK: - Timeline (one entry at every lesson transition)

struct LessonEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot
    var current: SharedLesson? { snapshot.current(at: date) }
    var next: SharedLesson? { snapshot.next(after: date) }
}

struct LessonProvider: TimelineProvider {
    func placeholder(in context: Context) -> LessonEntry { LessonEntry(date: .now, snapshot: .sample) }
    func getSnapshot(in context: Context, completion: @escaping (LessonEntry) -> Void) {
        let s = SharedStore.load()
        completion(LessonEntry(date: .now, snapshot: s.lessons.isEmpty && context.isPreview ? .sample : s))
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<LessonEntry>) -> Void) {
        let s = SharedStore.load()
        let now = Date()
        var dates = Set([now])
        for l in s.lessons where l.end > now { if l.start > now { dates.insert(l.start) }; dates.insert(l.end) }
        let sorted = dates.sorted().prefix(60)
        let entries = sorted.map { LessonEntry(date: $0, snapshot: s) }
        let refresh = Calendar.current.date(byAdding: .hour, value: 3, to: now)!
        completion(Timeline(entries: entries, policy: .after(min(refresh, sorted.last ?? refresh))))
    }
}

extension WidgetSnapshot {
    static var sample: WidgetSnapshot {
        let now = Date()
        return WidgetSnapshot(updated: now, student: "Léa", lessons: [
            SharedLesson(subject: "Mathématiques", code: "MATHS", room: "B204", teacher: "M. Martin", start: now.addingTimeInterval(-1200), end: now.addingTimeInterval(2100), cancelled: false, with: ""),
            SharedLesson(subject: "Anglais", code: "AGL1", room: "A101", teacher: "Mme Smith", start: now.addingTimeInterval(2400), end: now.addingTimeInterval(5700), cancelled: false, with: "Hugo"),
        ], average: 15.4, classAverage: 12.8, period: "Trimestre 1", todo: 4, tests: 1, unread: 2, palette: 0)
    }
}

// MARK: - Lesson widget

struct LessonWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "ArdoiseLesson", provider: LessonProvider()) { e in
            LessonWidgetView(entry: e).containerBackground(for: .widget) { Color(.systemBackground) }
        }
        .configurationDisplayName("Cours en direct")
        .description("Le cours en cours ou le prochain, avec le temps restant.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryRectangular, .accessoryCircular, .accessoryInline])
    }
}

struct LessonWidgetView: View {
    @Environment(\.widgetFamily) private var family
    let entry: LessonEntry

    var body: some View {
        let accent = Palettes.color(entry.snapshot.palette)
        let lesson = entry.current ?? entry.next
        let live = entry.current != nil
        switch family {
        case .accessoryInline:
            if let l = lesson {
                Text(live ? "\(subjectEmoji(l.subject)) \(l.subject) · fin \(l.end.hm)" : "\(subjectEmoji(l.subject)) \(l.start.hm) \(l.subject)")
            } else { Text("Pas de cours") }
        case .accessoryCircular:
            if let l = lesson, live {
                ProgressView(timerInterval: safeRange(l.start, l.end), countsDown: true) { Text(subjectEmoji(l.subject)) } currentValueLabel: { Text(subjectEmoji(l.subject)) }
                    .progressViewStyle(.circular)
            } else if let l = lesson {
                VStack(spacing: 0) { Text(subjectEmoji(l.subject)); Text(l.start.hm).font(.caption2.bold()) }
            } else { Image(systemName: "checkmark.circle") }
        case .accessoryRectangular:
            if let l = lesson {
                VStack(alignment: .leading, spacing: 1) {
                    Text("\(subjectEmoji(l.subject)) \(l.subject)").font(.headline).lineLimit(1)
                    Text([l.room.isEmpty ? nil : l.room, live ? nil : "à \(l.start.hm)"].compactMap { $0 }.joined(separator: " · ")).font(.caption).lineLimit(1)
                    if live {
                        HStack(spacing: 4) { Text(timerInterval: safeRange(entry.date, l.end), countsDown: true).monospacedDigit(); Text("restantes") }.font(.caption)
                    }
                }
            } else { Text("Aucun cours à venir").font(.caption) }
        default:
            if let l = lesson {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text(live ? "EN COURS" : (Calendar.current.isDateInToday(l.start) ? "PROCHAIN" : l.start.formatted(.dateTime.weekday(.wide)).uppercased()))
                            .font(.caption2.weight(.heavy)).foregroundStyle(accent)
                        Spacer()
                        Text(subjectEmoji(l.subject))
                    }
                    Text(l.subject).font(.headline).lineLimit(family == .systemSmall ? 2 : 1).minimumScaleFactor(0.8)
                    Text([l.room.isEmpty ? nil : "Salle \(l.room)", family == .systemMedium ? l.teacher : nil].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    Spacer(minLength: 0)
                    if live {
                        Text(timerInterval: safeRange(entry.date, l.end), countsDown: true).font(.title2.bold().monospacedDigit()).foregroundStyle(accent)
                        ProgressView(timerInterval: safeRange(l.start, l.end), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.tint(accent)
                    } else {
                        Text("\(l.start.hm) – \(l.end.hm)").font(.title3.bold().monospacedDigit()).foregroundStyle(accent)
                    }
                    if family == .systemMedium {
                        if !l.with.isEmpty { Label("Avec \(l.with)", systemImage: "person.2.fill").font(.caption2).foregroundStyle(accent) }
                        if live, let n = entry.next { Text("Ensuite : \(n.start.hm) \(n.subject)").font(.caption2).foregroundStyle(.secondary).lineLimit(1) }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    Image(systemName: "sun.max.fill").font(.title).foregroundStyle(accent)
                    Text("Pas de cours à venir").font(.headline)
                    Text("Ouvre Ardoise pour mettre à jour.").font(.caption).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        }
    }
}

// MARK: - Summary widget

struct SummaryWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "ArdoiseSummary", provider: LessonProvider()) { e in
            SummaryView(entry: e).containerBackground(for: .widget) { Color(.systemBackground) }
        }
        .configurationDisplayName("Résumé")
        .description("Moyenne, devoirs à faire et messages non lus.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular])
    }
}

struct SummaryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: LessonEntry
    var body: some View {
        let s = entry.snapshot
        let accent = Palettes.color(s.palette)
        if family == .accessoryCircular {
            Gauge(value: min(max(s.average ?? 0, 0), 20), in: 0...20) { Text("Moy") } currentValueLabel: { Text(s.average.map { String(format: "%.1f", $0) } ?? "–") }
                .gaugeStyle(.accessoryCircularCapacity)
        } else {
            HStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Moyenne").font(.caption).foregroundStyle(.secondary)
                    Text(s.average.map { String(format: "%.2f", $0).replacingOccurrences(of: ".", with: ",") } ?? "—").font(.system(size: 34, weight: .bold, design: .rounded)).foregroundStyle(accent)
                    if let c = s.classAverage { Text("Classe \(String(format: "%.2f", c).replacingOccurrences(of: ".", with: ","))").font(.caption2).foregroundStyle(.secondary) }
                    Spacer(minLength: 0)
                    Text(s.period).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
                if family == .systemMedium {
                    Divider()
                    VStack(alignment: .leading, spacing: 10) {
                        Label("\(s.todo) devoir\(s.todo > 1 ? "s" : "") à faire", systemImage: "checklist")
                        Label("\(s.tests) contrôle\(s.tests > 1 ? "s" : "")", systemImage: "exclamationmark.circle")
                        Label("\(s.unread) message\(s.unread > 1 ? "s" : "") non lu\(s.unread > 1 ? "s" : "")", systemImage: "envelope")
                    }
                    .font(.caption.weight(.medium)).foregroundStyle(.primary).symbolRenderingMode(.hierarchical).tint(accent)
                    Spacer(minLength: 0)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

// MARK: - Live Activity (lock screen + Dynamic Island)

struct LessonLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: LessonActivityAttributes.self) { ctx in
            LockScreenLesson(state: ctx.state)
                .activityBackgroundTint(Color.black.opacity(0.35))
                .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { ctx in
            let s = ctx.state
            let accent = Palettes.color(s.palette)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label { Text(s.live ? "En cours" : "Bientôt").font(.caption2) } icon: { Text(s.emoji) }.foregroundStyle(accent)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(timerInterval: safeRange(Date(), s.live ? s.end : s.start), countsDown: true).monospacedDigit().font(.caption.bold())
                        .multilineTextAlignment(.trailing).frame(maxWidth: 70)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(s.subject).font(.headline).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text([s.room.isEmpty ? nil : "Salle \(s.room)", s.teacher.isEmpty ? nil : s.teacher, "\(s.start.hm) – \(s.end.hm)"].compactMap { $0 }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary)
                        if s.live {
                            ProgressView(timerInterval: safeRange(s.start, s.end), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.tint(accent)
                        }
                        if !s.next.isEmpty { Text("Ensuite : \(s.next)").font(.caption2).foregroundStyle(.secondary).lineLimit(1) }
                    }
                }
            } compactLeading: {
                Text(s.emoji)
            } compactTrailing: {
                Text(timerInterval: safeRange(Date(), s.live ? s.end : s.start), countsDown: true).monospacedDigit().font(.caption2.bold())
                    .foregroundStyle(accent).frame(maxWidth: 44)
            } minimal: {
                Text(s.emoji)
            }
            .keylineTint(accent)
        }
    }
}

/// Lock screen banner: subject, room, remaining time and progress — like the Android Live Update.
struct LockScreenLesson: View {
    let state: LessonActivityAttributes.ContentState
    var body: some View {
        let accent = Palettes.color(state.palette)
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 12) {
                Text(state.emoji).font(.system(size: 28)).frame(width: 48, height: 48).background(accent.opacity(0.3), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(state.live ? "EN COURS" : "PROCHAIN COURS").font(.caption2.weight(.heavy)).foregroundStyle(accent)
                    Text(state.subject).font(.headline).foregroundStyle(.white).lineLimit(1)
                    Text([state.room.isEmpty ? nil : "Salle \(state.room)", state.teacher.isEmpty ? nil : state.teacher].compactMap { $0 }.joined(separator: " · "))
                        .font(.caption).foregroundStyle(.white.opacity(0.75)).lineLimit(1)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 0) {
                    Text(timerInterval: safeRange(Date(), state.live ? state.end : state.start), countsDown: true)
                        .font(.title2.bold().monospacedDigit()).foregroundStyle(.white).multilineTextAlignment(.trailing).frame(maxWidth: 100)
                    Text(state.live ? "restantes" : "avant le début").font(.caption2).foregroundStyle(.white.opacity(0.7))
                }
            }
            if state.live {
                ProgressView(timerInterval: safeRange(state.start, state.end), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.tint(accent)
            }
            HStack {
                Text("\(state.start.hm) – \(state.end.hm)").font(.caption.monospacedDigit())
                Spacer()
                if !state.next.isEmpty { Text("Ensuite : \(state.next)").font(.caption).lineLimit(1) }
            }
            .foregroundStyle(.white.opacity(0.75))
        }
        .padding(16)
    }
}
