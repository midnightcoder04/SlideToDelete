import SlideCore
import SwiftUI

struct RemindersView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase

    private var settings: ReminderSettings { model.reminders.settings }

    var body: some View {
        Form {
            if model.reminders.isBlocked, settings.isAnyOn {
                Section {
                    Label("Notifications are off for SlideToDelete, so reminders cannot appear.", systemImage: "bell.slash")
                    Button("Open Settings") { if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) } }
                }
            }
            Section {
                Toggle("Weekly round", isOn: binding(\.weekly)).accessibilityIdentifier("remindWeekly")
                if settings.weekly {
                    Picker("Day", selection: binding(\.weekday)) {
                        ForEach(days, id: \.self) { Text(Calendar.current.standaloneWeekdaySymbols[$0 - 1]).tag($0) }
                    }
                }
                Toggle(isOn: binding(\.monthly)) {
                    Text("Monthly review")
                    Text("On the 1st, with last month's photos")
                }
                .accessibilityIdentifier("remindMonthly")
                if settings.weekly || settings.monthly { DatePicker("Time", selection: time, displayedComponents: .hourAndMinute) }
            }
            Section {
                Toggle("Low storage", isOn: binding(\.lowStorage)).accessibilityIdentifier("remindLow")
                if settings.lowStorage {
                    Picker("When less is free than", selection: binding(\.lowBytes)) {
                        ForEach(ReminderSettings.lowPresets, id: \.self) { Text($0.sizeText).tag($0) }
                    }
                }
            } footer: {
                Text("iOS decides when the app may check, so this one can come late.")
            }
            Section {} footer: { Text("At most one reminder a day. A kind you dismiss twice in a row pauses for four weeks.") }
        }
        .navigationTitle("Reminders")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: phase) { if phase == .active { await model.reminders.refresh() } }
    }

    /// Starting with the first day of the week here.
    private var days: [Int] { (0..<7).map { (Calendar.current.firstWeekday - 1 + $0) % 7 + 1 } }

    private func binding<T>(_ path: WritableKeyPath<ReminderSettings, T>) -> Binding<T> {
        Binding { settings[keyPath: path] } set: { value in
            var new = settings
            new[keyPath: path] = value
            Task { await model.reminders.change(new) }
        }
    }

    private var time: Binding<Date> {
        let minute = binding(\.minute)
        return Binding {
            Calendar.current.date(bySettingHour: minute.wrappedValue / 60, minute: minute.wrappedValue % 60, second: 0, of: .now) ?? .now
        } set: {
            let parts = Calendar.current.dateComponents([.hour, .minute], from: $0)
            minute.wrappedValue = (parts.hour ?? 0) * 60 + (parts.minute ?? 0)
        }
    }
}
