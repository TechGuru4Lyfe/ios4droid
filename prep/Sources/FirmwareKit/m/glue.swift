import CryptoKit
import Foundation
import Glibc
public struct FirmwareError: Error, CustomStringConvertible, Sendable {
    public enum Code: String, Sendable { case keyMissing, shaMismatch, unsupported, activationFailed, oneshotFailed, diskFull, `internal` }
    public var code: Code, message: String, piece: String?
    public init(_ code: Code, _ message: String, piece: String? = nil) { self.code = code; self.message = message; self.piece = piece }
    public var description: String { "\(code.rawValue): \(message)" }
}
public struct IPSWArchive: Sendable { public let url: URL; public init(_ u: URL) { url = u }
    public func read(_ m: String) throws -> Data { try Data(contentsOf: url.appendingPathComponent(m)) } }
extension Optional { func filled(_ what: String) throws -> Wrapped { guard let self else { throw FirmwareError(.internal, "\(what) not set") }; return self } }
func mutablePlistDictionary(from data: Data, format: UnsafeMutablePointer<PropertyListSerialization.PropertyListFormat>? = nil) throws -> NSMutableDictionary? {
    var f = PropertyListSerialization.PropertyListFormat.xml
    let r = try PropertyListSerialization.propertyList(from: data, options: .mutableContainersAndLeaves, format: &f)
    format?.pointee = f
    if let m = r as? NSMutableDictionary { return m }
    return (r as? [String: Any]).map { NSMutableDictionary(dictionary: $0) }
}
public enum FirmwareDiagnostics { public static func write(_ d: Data) { FileHandle.standardError.write(d) } }
enum Preparer { static func sha256(_ d: Data) -> String { SHA256.hash(data: d).hexString } }
import zlib
let COMPRESSION_ZLIB = 0
func compression_decode_buffer(_ d: UnsafeMutablePointer<UInt8>, _ dn: Int, _ s: [UInt8], _ sn: Int, _ x: Any?, _ a: Int) -> Int {
    var z = z_stream(); inflateInit2_(&z, -15, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)); defer { inflateEnd(&z) }
    var s = s
    return s.withUnsafeMutableBufferPointer { p in z.next_in = p.baseAddress; z.avail_in = UInt32(sn); z.next_out = d; z.avail_out = UInt32(dn)
        _ = inflate(&z, Z_FINISH); return Int(z.total_out) }
}
let junkNames: Set<String> = [".fseventsd", ".Trashes", ".Spotlight-V100", ".DS_Store", ".TemporaryItems"]
func autoreleasepool<T>(_ f: () throws -> T) rethrows -> T { try f() }
