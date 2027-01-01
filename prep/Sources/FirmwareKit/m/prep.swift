import CryptoKit
import Foundation
import HostRuntime
import Glibc
public enum Prep {
    static func p(_ s: String) { print(s); fflush(stdout) }
    static func rewrite(_ v: any VolumeFiles, _ path: String, _ edit: (NSMutableDictionary) throws -> Void) throws {
        var fmt = PropertyListSerialization.PropertyListFormat.xml
        guard let d = try mutablePlistDictionary(from: v.contents(at: path), format: &fmt) else { throw FirmwareError(.unsupported, path) }
        try edit(d)
        try v.put(PropertyListSerialization.data(fromPropertyList: d, format: fmt == .binary ? .binary : .xml, options: 0), at: path)
    }
    static func copyTree(_ from: any VolumeFiles, _ path: String, to: any VolumeFiles, _ dst: String, _ own: inout [(String, UInt32, UInt32)]) throws {
        let item = try from.item(at: path).filled(path)
        if !dst.isEmpty { own.append((dst, item.uid, item.gid)) }
        switch item.kind {
        case .symlink: return try to.makeSymlink(dst, to: from.destinationOfSymlink(at: path))
        case .folder:
            if !to.exists(dst) { try to.makeDirectory(dst) }
            for n in try from.contentsOfDirectory(at: path).sorted() where !junkNames.contains(n) {
                try copyTree(from, path + "/" + n, to: to, dst.isEmpty ? n : dst + "/" + n, &own) }
        case .file: try to.put(from.contents(at: path), at: dst)
        }
        try to.setMode(dst, item.mode & 0o7777)
        try to.setModified(dst, item.modified)
    }
    /// fwprep IPSWDIR entry.json OUT [it_keybag]
    public static func run(_ a: [String]) async throws {
        let ipsw = URL(fileURLWithPath: a[1]), out = URL(fileURLWithPath: a[3]), fm = FileManager.default
        let e = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: a[2]))) as! [String: Any]
        let keys = e["keys"] as! [String: [String: String]]
        let dec = out.appendingPathComponent("dec"); try fm.createDirectory(at: dec, withIntermediateDirectories: true)
        func f(_ n: String) -> URL { dec.appendingPathComponent(n) }
        func find(_ n: String) -> URL {
            for d in ["", "Firmware/dfu/", "Firmware/all_flash/all_flash.n90ap.production/"] where fm.fileExists(atPath: ipsw.path + "/" + d + n) { return ipsw.appendingPathComponent(d + n) }
            return ipsw.appendingPathComponent(n) }
        func img3(_ c: String) throws -> Data { let k = keys[c]!; return try IMG3.decrypt(Data(contentsOf: find(k["file"]!)), iv: Data(hex: k["iv"]!)!, key: Data(hex: k["key"]!)!) }
        if !fm.fileExists(atPath: f("rootfs.dmg").path) {
            let k = keys["kernelcache"]!
            try IMG3.kernel(Data(contentsOf: find(k["file"]!)), iv: Data(hex: k["iv"]!)!, key: Data(hex: k["key"]!)!).kernel.write(to: f("kernelcache.mach"))
            for c in ["DeviceTree", "iBoot", "AppleLogo", "UpdateRamDisk"] { try img3(c).write(to: f(c + ".bin")) }
            try VFDecrypt.decrypt(input: find(keys["rootfs"]!["file"]!), output: f("rootfs.dmg"), key: Data(hex: keys["rootfs"]!["key"]!)!)
            p("decrypted")
        }
        let seed = "iphone4-8A293-default"
        let ident = try UnitIdentity.synthesize(seed: seed, storage: "16g", modelNumber: KBoot.Board.n90.modelNumber).addingIMEI(seed: seed)
        try ident.json().write(to: out.appendingPathComponent("identity.json"))
        try KBoot.write(decrypted: dec, to: out.appendingPathComponent("kboot.bin"), identity: ident)
        try Data(repeating: 0xFF, count: 1 << 20).write(to: out.appendingPathComponent("nor.bin"))
        p("kboot")
        let geo = K48NAND.Geometry.k48With16GB, mbr = out.appendingPathComponent("mbr.bin")
        try K48NAND.makeMBR(geometry: geo, systemMiB: 1280).write(to: mbr)
        let parts = try K48NAND.partitions(mbr: [UInt8](Data(contentsOf: mbr)))
        let system = out.appendingPathComponent("system.img"), data = out.appendingPathComponent("data.img")
        try? fm.removeItem(at: system); try? fm.removeItem(at: data)
        try UDIF.extractRootfs(dmg: f("rootfs.dmg"), to: system)
        if !fm.fileExists(atPath: out.path + "/rootfs.hfs") { try fm.copyItem(at: system, to: out.appendingPathComponent("rootfs.hfs")) }
        let newest = try HFSPlusVolume(system).newestDate()
        try HFSPlusWriter.grow(system, toBytes: parts[0].count * 4096)
        let D = "System/Library/LaunchDaemons/"
        try HFSPlusWriter.makeHFS(data, size: Int64(parts[1].count) * 4096, journaled: true, date: newest)
        var own: [(String, UInt32, UInt32)] = []
        try HFSPlusWriter.edit(system, date: newest) { v in
            try v.put(Data("/dev/disk0s1 / hfs rw 0 1\n/dev/disk0s2 /private/var hfs rw,nosuid,nodev 0 2\n".utf8), at: "private/etc/fstab")
            try rewrite(v, D + "com.apple.SpringBoard.plist") { d in
                let env = NSMutableDictionary(dictionary: d["EnvironmentVariables"] as? [String: Any] ?? [:])
                env["CA_ENABLE_OGL"] = "0"; env["MBX2D_PAGE_FLIP"] = "0"; d["EnvironmentVariables"] = env
                d["StandardOutPath"] = "/dev/console"; d["StandardErrorPath"] = "/dev/console" }
            try rewrite(v, D + "com.apple.BTServer.plist") { $0["Disabled"] = true }
            let r = try Activation.run(on: v, "usr/libexec/lockdownd")
            p("lockdownd: \(r.patch?.strategy ?? "-") @\(r.patch?.offset ?? -1)")
            // 5.0 on, whose system files are compressed on the volume: the app's agent in a plain file of fixed size, which it
            // can replace in place (4.0's is put in by the app)
            if a.count > 5 {
                var g = try Data(contentsOf: URL(fileURLWithPath: a[5])); g.append(Data(repeating: 0, count: 65536 - g.count))
                try v.put(g, at: "usr/libexec/CrashHousekeeping", mode: 0o755)
            }
            try HFSPlusWriter.edit(data, date: newest) { dv in
                try copyTree(v, "private/var", to: dv, "", &own)
                if a.count > 5 {       // locationd asks the app, not Apple
                    let d: [String: Any] = ["AppleLocationServer": "http://10.0.2.100:8080/clls/wloc", "AppleLocationServerRequiresCert": false]
                    try dv.put(PropertyListSerialization.data(fromPropertyList: d, format: .xml, options: 0), at: "mobile/Library/Preferences/com.apple.locationd.plist")
                    own.append(("mobile/Library/Preferences/com.apple.locationd.plist", 501, 501))
                }
            }
        }
        let sv = try HFSPlusVolume(system, writable: true); _ = try sv.normalize(after: newest, to: newest)
        let dv = try HFSPlusVolume(data, writable: true)
        for (path, u, g) in own { _ = try dv.setOwner([path], uid: u, gid: g) }
        if a.count > 5 { try dv.setContentProtection() }     // as a restore formats it; 5.0's locationd and installd need it
        _ = try dv.normalize(after: newest, to: newest, uuid: Array([UInt8](SHA256.hash(data: Data("k48 data volume \(seed)".utf8))).prefix(8)))
        p("volumes: \(own.count) items in /private/var")
        let wh = try DeviceTree(Data(contentsOf: f("DeviceTree.bin"))).props.values.contains { $0["metadata-whitening"] != nil }
        let nand = out.appendingPathComponent("nand")
        try await K48NAND.build(geometry: geo, mbr: mbr, kernelVersion: K48NAND.kernelVersion(kernelcache: f("kernelcache.mach")),
            epoch: K48NAND.signatureEpoch(kernelcache: f("kernelcache.mach")), system: system, data: .image(data), out: nand, force: true, whitening: wh, log: { p($0) })
        if a.count > 4 {
            let src = try HFSPlusVolume(f("UpdateRamDisk.bin")), rd = out.appendingPathComponent("rd.dmg")
            p("ramdisk \(src.totalBlocks)x\(src.blockSize) free \(src.freeBlocks)")
            try? fm.removeItem(at: rd); try HFSPlusWriter.makeHFS(rd, size: 48 << 20, journaled: false, date: newest)
            var o2: [(String, UInt32, UInt32)] = []
            // read side goes through a writer on a private copy of the ramdisk
            let tmp = out.appendingPathComponent("rd-src.dmg"); try? fm.removeItem(at: tmp); try fm.copyItem(at: f("UpdateRamDisk.bin"), to: tmp)
            try HFSPlusWriter.edit(rd, date: newest) { w in
                for i in try src.paths().filter({ !$0.path.isEmpty && !junkNames.contains(String($0.path.split(separator: "/")[0])) }).sorted(by: { $0.path.split(separator: "/").count < $1.path.split(separator: "/").count }) {
                    o2.append((i.path, i.record.uid, i.record.gid))
                    if i.record.isSymlink { try w.makeSymlink(i.path, to: String(decoding: src.contents(i.record), as: UTF8.self)); continue }
                    if i.record.kind == .folder { try w.makeDirectory(i.path) } else { try w.put(Data(src.contents(i.record)), at: i.path) }
                    try w.setMode(i.path, i.record.mode & 0o7777)
                }
                try w.makeDirectory("usr/local/bin")
                try w.put(Data(contentsOf: URL(fileURLWithPath: a[4])), at: "usr/local/bin/restored_external", mode: 0o755)
            }
            let rv = try HFSPlusVolume(rd, writable: true); for (path, u, g) in o2 { _ = try rv.setOwner([path], uid: u, gid: g) }
            try KBoot.write(decrypted: dec, to: out.appendingPathComponent("kboot-restore.bin"), identity: ident, ramdisk: rd)
        }
        p("done")
    }
}
