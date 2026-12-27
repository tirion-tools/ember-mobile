import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var store: EmberStore
    @State private var showingAdd = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack(spacing: 10) {
                        Image(systemName: store.apnsConnected ? "bell.badge.fill" : "clock.arrow.circlepath")
                            .foregroundStyle(store.apnsConnected ? .orange : .secondary)
                        Text(store.apnsConnected
                             ? "Instant zero-knowledge doorbell alerts are active."
                             : "Allow notifications for instant alerts when a family device flags a high-risk email.")
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }

                if store.views.isEmpty {
                    Section {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("No family devices yet")
                                .font(.headline)
                            Text("Tap + and paste or scan an ember-v1 pairing code from a family member's Graphein or Hearth app. You will only see encrypted status summaries — never email contents, subjects, or senders.")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 6)
                    }
                } else {
                    Section("Family devices") {
                        ForEach(store.views) { view in
                            MemberCardRow(view: view)
                                .swipeActions(edge: .trailing) {
                                    Button(role: .destructive) {
                                        Task { await store.removeMember(deviceId: view.device_id) }
                                    } label: {
                                        Label("Remove", systemImage: "trash")
                                    }
                                }
                        }
                    }
                }
            }
            .navigationTitle("Ember")
            .refreshable {
                await store.refreshAll(allowNotify: true)
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showingAdd = true
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("Add family device")
                }
            }
            .sheet(isPresented: $showingAdd) {
                AddDeviceView()
                    .environmentObject(store)
            }
            .task {
                await store.refreshAll(allowNotify: true)
            }
        }
    }
}

private struct MemberCardRow: View {
    let view: EmberMemberView

    private var badgeColor: Color {
        if view.cold || view.status_color == "red" { return .red }
        if view.status_color == "green" { return .green }
        return .orange
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(view.device_name)
                    .font(.headline)
                Text(view.appDisplayName)
                    .font(.caption2.weight(.semibold))
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(Color.secondary.opacity(0.18), in: Capsule())
                Spacer()
                Text(view.status_label)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(badgeColor)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(badgeColor.opacity(0.16), in: Capsule())
            }

            HStack(spacing: 6) {
                Text(view.headline)
                if !view.age_label.isEmpty {
                    Text("· \(view.age_label)")
                }
            }
            .font(.subheadline)
            .foregroundStyle(.secondary)

            if let err = view.error, !err.isEmpty {
                Text(err)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            ForEach(view.alerts.prefix(3), id: \.self) { alert in
                Text("• \(alert.title)")
                    .font(.footnote)
            }
        }
        .padding(.vertical, 4)
    }
}
