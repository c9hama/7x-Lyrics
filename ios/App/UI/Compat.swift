import SwiftUI

// Small stand-ins that let the phone screens build for iOS 15 as well (the TrollStore build),
// while using the current forms where the system has them.

/// A navigation stack: `NavigationStack` from iOS 16, the older `NavigationView` before.
struct Stack<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        if #available(iOS 16.0, *) {
            NavigationStack { content() }
        } else {
            NavigationView { content() }.navigationViewStyle(.stack)
        }
    }
}

extension View {
    /// `onChange` in a form every supported iOS has: the action gets the new value.
    @ViewBuilder
    func onChangeCompat<Value: Equatable>(of value: Value, _ action: @escaping (Value) -> Void) -> some View {
        if #available(iOS 17.0, *) {
            onChange(of: value) { _, new in action(new) }
        } else {
            onChange(of: value) { new in action(new) }
        }
    }
}
