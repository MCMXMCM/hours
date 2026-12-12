import Foundation
import SQLite3

/// Opens a database that does not change while the app runs, as every one
/// shipped in the app bundle is: read-only and immutable. SQLite then takes
/// no file lock on it. A query still running when iOS suspends the app (the
/// first launch's reading of the corpus, a search) would otherwise hold a
/// shared lock, and RunningBoard ends a suspended app that holds one
/// (0xdead10cc), as it once did over the shared catalog.
enum ImmutableSQLiteDatabase {
    static func open(_ url: URL, _ database: inout OpaquePointer?) -> Int32 {
        sqlite3_open_v2(
            uri(for: url),
            &database,
            SQLITE_OPEN_READONLY | SQLITE_OPEN_URI,
            nil
        )
    }

    /// The file's URI, its path percent-encoded, marked immutable.
    static func uri(for url: URL) -> String {
        var components = URLComponents()
        components.scheme = "file"
        components.path = url.standardizedFileURL.path
        components.query = "immutable=1"
        return components.string ?? "file:\(url.path)?immutable=1"
    }
}
