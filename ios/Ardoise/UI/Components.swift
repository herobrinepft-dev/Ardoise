import SwiftUI

// MARK: - Surfaces

/// Card background: grouped style by default, translucent "Liquid Glass" material when enabled.
struct CardStyle: ViewModifier {
    @Environment(AppModel.self) private var model
    var padding: CGFloat = 16
    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                if model.settings.liquidGlass {
                    RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.ultraThinMaterial)
                        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(.white.opacity(0.25), lineWidth: 0.8))
                        .shadow(color: .black.opacity(0.08), radius: 12, y: 4)
                } else {
                    RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Color(.secondarySystemGroupedBackground))
                }
            }
    }
}

extension View {
    func card(padding: CGFloat = 16) -> some View { modifier(CardStyle(padding: padding)) }

    /// Page background (a soft accent gradient behind glass cards).
    func pageBackground() -> some View { modifier(PageBackground()) }
}

struct PageBackground: ViewModifier {
    @Environment(AppModel.self) private var model
    func body(content: Content) -> some View {
        content.background {
            if model.settings.liquidGlass {
                LinearGradient(colors: [model.accent.opacity(0.35), Color(.systemGroupedBackground), model.accent.opacity(0.15)],
                               startPoint: .topLeading, endPoint: .bottomTrailing).ignoresSafeArea()
            } else {
                Color(.systemGroupedBackground).ignoresSafeArea()
            }
        }
    }
}

struct SectionTitle: View {
    let title: String
    var action: String? = nil
    var onAction: (() -> Void)? = nil
    var body: some View {
        HStack {
            Text(title).font(.title3.bold())
            Spacer()
            if let action, let onAction { Button(action, action: onAction).font(.subheadline.weight(.semibold)) }
        }
        .padding(.horizontal, 4)
    }
}

struct EmptyState: View {
    let symbol: String
    let title: String
    var message: String = ""
    var body: some View {
        ContentUnavailableView {
            Label(title, systemImage: symbol)
        } description: {
            if !message.isEmpty { Text(message) }
        }
    }
}

struct ErrorBanner: View {
    let text: String
    var retry: (() -> Void)? = nil
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
            Text(text).font(.subheadline)
            Spacer(minLength: 0)
            if let retry { Button("Réessayer", action: retry).font(.subheadline.bold()) }
        }
        .card(padding: 12)
    }
}

struct CacheBadge: View {
    let time: Date?
    var body: some View {
        if let time {
            Label("Hors ligne · \(time.formatted(.relative(presentation: .named)))", systemImage: "icloud.slash")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}

// MARK: - Grades

func gradeColor(_ v: Double?) -> Color {
    guard let v else { return .secondary }
    switch v {
    case 16...: return .green
    case 13..<16: return .teal
    case 10..<13: return .orange
    default: return .red
    }
}

struct GradePill: View {
    let text: String
    let value: Double?
    var big = false
    var body: some View {
        Text(text)
            .font(big ? .title2.weight(.bold).monospacedDigit() : .subheadline.weight(.bold).monospacedDigit())
            .foregroundStyle(gradeColor(value))
            .padding(.horizontal, big ? 12 : 8).padding(.vertical, big ? 6 : 4)
            .background(gradeColor(value).opacity(0.14), in: Capsule())
    }
}

struct SubjectIcon: View {
    let name: String
    let code: String
    var color: String = ""
    var size: CGFloat = 40
    var body: some View {
        Text(subjectEmoji(name))
            .font(.system(size: size * 0.5))
            .frame(width: size, height: size)
            .background(subjectColor(code, color).opacity(0.18), in: RoundedRectangle(cornerRadius: size * 0.3, style: .continuous))
    }
}

// MARK: - Avatar

struct AvatarView: View {
    @Environment(AppModel.self) private var model
    let student: Student
    var size: CGFloat = 44
    var body: some View {
        let style = model.avatarStyle(student)
        let color = Palettes.color(style.color)
        Group {
            switch style.kind {
            case .customPhoto where model.customPhoto(student) != nil:
                Image(uiImage: model.customPhoto(student)!).resizable().scaledToFill()
            case .schoolPhoto where model.photos[student.id] != nil:
                Image(uiImage: model.photos[student.id]!).resizable().scaledToFill()
            case .icon:
                Image(systemName: AvatarStyle.icons[min(style.icon, AvatarStyle.icons.count - 1)])
                    .font(.system(size: size * 0.42, weight: .semibold)).foregroundStyle(.white)
                    .frame(maxWidth: .infinity, maxHeight: .infinity).background(color.gradient)
            default:
                Text(student.initials).font(.system(size: size * 0.38, weight: .bold, design: .rounded)).foregroundStyle(.white)
                    .frame(maxWidth: .infinity, maxHeight: .infinity).background(color.gradient)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
    }
}

struct ProfileBadge: View {
    let profile: Profiles.Profile
    var size: CGFloat = 40
    var body: some View {
        Group {
            if let img = Profiles.photo(profile.id) {
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                let initials = profile.title.split(separator: " ").prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
                Text(initials.isEmpty ? "?" : initials).font(.system(size: size * 0.38, weight: .bold, design: .rounded)).foregroundStyle(.white)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color(hex: Palettes.all[profile.id.utf8.reduce(0) { $0 + Int($1) } % Palettes.all.count].seed).gradient)
            }
        }
        .frame(width: size, height: size).clipShape(Circle())
    }
}

// MARK: - HTML / Markdown

struct HTMLText: View {
    let html: String
    var body: some View {
        Text(stripHTML(html)).textSelection(.enabled).frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Lightweight Markdown renderer for AI answers: headings, lists, quotes, tables, inline styles.
struct MarkdownView: View {
    let text: String

    private enum Block: Hashable { case heading(Int, String), bullet(String, Int), numbered(String, String), quote(String), table([[String]]), code(String), paragraph(String), rule }

    private var blocks: [Block] {
        var out: [Block] = []
        var table: [[String]] = []
        var code: [String]? = nil
        func flushTable() { if !table.isEmpty { out.append(.table(table)); table = [] } }
        for raw in text.components(separatedBy: "\n") {
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line.hasPrefix("```") {
                if let c = code { out.append(.code(c.joined(separator: "\n"))); code = nil } else { flushTable(); code = [] }
                continue
            }
            if code != nil { code!.append(raw); continue }
            if line.hasPrefix("|") {
                let cells = line.trimmingCharacters(in: CharacterSet(charactersIn: "|")).components(separatedBy: "|").map { $0.trimmingCharacters(in: .whitespaces) }
                if !cells.allSatisfy({ $0.allSatisfy { "-: ".contains($0) } }) { table.append(cells) }
                continue
            }
            flushTable()
            if line.isEmpty { continue }
            if line == "---" || line == "***" { out.append(.rule); continue }
            if let m = line.range(of: "^#{1,6} ", options: .regularExpression) {
                out.append(.heading(line[m].count - 1, String(line[m.upperBound...])))
            } else if line.hasPrefix("- ") || line.hasPrefix("* ") || line.hasPrefix("• ") {
                let indent = raw.prefix { $0 == " " }.count / 2
                out.append(.bullet(String(line.dropFirst(2)), indent))
            } else if let m = line.range(of: "^\\d+[.)] ", options: .regularExpression) {
                out.append(.numbered(String(line[m]).trimmingCharacters(in: .whitespaces), String(line[m.upperBound...])))
            } else if line.hasPrefix(">") {
                out.append(.quote(line.dropFirst().trimmingCharacters(in: .whitespaces)))
            } else {
                out.append(.paragraph(line))
            }
        }
        flushTable()
        if let c = code { out.append(.code(c.joined(separator: "\n"))) }
        return out
    }

    private func inline(_ s: String) -> Text {
        if let a = try? AttributedString(markdown: s, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)) { return Text(a) }
        return Text(s)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(blocks.enumerated()), id: \.offset) { _, b in
                switch b {
                case .heading(let l, let t): inline(t).font(l <= 1 ? .title2.bold() : l == 2 ? .title3.bold() : .headline).padding(.top, 4)
                case .bullet(let t, let indent):
                    HStack(alignment: .firstTextBaseline, spacing: 8) { Text("•").foregroundStyle(.tint); inline(t) }.padding(.leading, CGFloat(indent) * 16)
                case .numbered(let n, let t):
                    HStack(alignment: .firstTextBaseline, spacing: 6) { Text(n).bold().foregroundStyle(.tint).monospacedDigit(); inline(t) }
                case .quote(let t):
                    HStack(spacing: 8) { RoundedRectangle(cornerRadius: 2).fill(.tint).frame(width: 3); inline(t).italic().foregroundStyle(.secondary) }
                case .code(let c):
                    Text(c).font(.callout.monospaced()).padding(10).frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 10))
                case .table(let rows):
                    ScrollView(.horizontal, showsIndicators: false) {
                        Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 6) {
                            ForEach(Array(rows.enumerated()), id: \.offset) { i, r in
                                GridRow { ForEach(Array(r.enumerated()), id: \.offset) { _, c in inline(c).font(i == 0 ? .subheadline.bold() : .subheadline) } }
                                if i == 0 { Divider() }
                            }
                        }
                        .padding(10)
                    }
                    .background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 10))
                case .rule: Divider()
                case .paragraph(let t): inline(t)
                }
            }
        }
        .textSelection(.enabled)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - Misc

extension Double {
    var grade: String { fmt(self) }
}

struct StatTile: View {
    let title: String
    let value: String
    let symbol: String
    var tint: Color = .accentColor
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Image(systemName: symbol).font(.headline).foregroundStyle(tint)
            Text(value).font(.title2.bold().monospacedDigit())
            Text(title).font(.caption).foregroundStyle(.secondary)
        }
        .card(padding: 14)
    }
}
