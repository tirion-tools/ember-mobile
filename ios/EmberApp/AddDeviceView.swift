import SwiftUI
import UIKit

struct AddDeviceView: View {
    @EnvironmentObject private var store: EmberStore
    @Environment(\.dismiss) private var dismiss

    @State private var pairingCode = ""
    @State private var offlineHours: UInt64 = 24
    @State private var errorMessage: String?
    @State private var saving = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Pairing code") {
                    TextField("ember-v1:...", text: $pairingCode, axis: .vertical)
                        .lineLimit(2...5)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button("Paste from clipboard") {
                        if let s = UIPasteboard.general.string {
                            pairingCode = s.trimmingCharacters(in: .whitespacesAndNewlines)
                        }
                    }
                }

                Section("Mark device as gone cold if quiet for") {
                    Picker("Offline threshold", selection: $offlineHours) {
                        Text("6 hours").tag(UInt64(6))
                        Text("24 hours").tag(UInt64(24))
                        Text("48 hours").tag(UInt64(48))
                    }
                    .pickerStyle(.segmented)
                }

                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("Watch a device")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") {
                        saving = true
                        errorMessage = nil
                        Task {
                            let err = await store.addMember(pairingCode: pairingCode, offlineAfterHours: offlineHours)
                            saving = false
                            if let err {
                                errorMessage = err
                            } else {
                                dismiss()
                            }
                        }
                    }
                    .disabled(saving || pairingCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}
