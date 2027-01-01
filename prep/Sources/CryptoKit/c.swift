import CCrypt
import Foundation
public struct Digest: Sequence, Sendable { public let b: [UInt8]; public func makeIterator() -> IndexingIterator<[UInt8]> { b.makeIterator() }; public static var byteCount: Int { 32 } }
func dg(_ w: Int32, _ d: [UInt8], _ n: Int) -> Digest { var o = [UInt8](repeating: 0, count: n); sh_digest(w, d, d.count, &o); return Digest(b: o) }
public protocol HashFunction { init(); mutating func update<D: DataProtocol>(data: D); func finalize() -> Digest }
public struct SHA256: HashFunction { var d: [UInt8] = []; public init() {}
  public static func hash<D: DataProtocol>(data: D) -> Digest { dg(2, [UInt8](data), 32) }
  public mutating func update<D: DataProtocol>(data: D) { d += data }; public func finalize() -> Digest { dg(2, d, 32) } }
public enum Insecure { public struct SHA1: HashFunction { var d: [UInt8] = []; public init() {}
  public static func hash<D: DataProtocol>(data: D) -> Digest { dg(1, [UInt8](data), 20) }
  public mutating func update<D: DataProtocol>(data: D) { d += data }; public func finalize() -> Digest { dg(1, d, 20) } } }
public struct SymmetricKey { let k: [UInt8]; public init<D: DataProtocol>(data: D) { k = [UInt8](data) } }
public struct HMAC<H> { let k: SymmetricKey; var d: [UInt8] = []; public init(key: SymmetricKey) { k = key }
 public mutating func update<D: DataProtocol>(data: D) { d += data }; public func finalize() -> Digest { Self.authenticationCode(for: d, using: k) }
 public static func authenticationCode<D: DataProtocol>(for d: D, using k: SymmetricKey) -> Digest {
  var o = [UInt8](repeating: 0, count: 20); let x = [UInt8](d); sh_hmac_sha1(k.k, k.k.count, x, x.count, &o); return Digest(b: o) } }
