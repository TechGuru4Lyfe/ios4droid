// From LightTouchMac (SandboxPatch.swift, JailbreakKernel.swift), GPL-2.0-or-later
import Foundation
enum SandboxPatch { enum Error: Swift.Error { case notMachO } }

struct Image {
    let bytes: [UInt8]
    let segs: [MachO.Segment]
    /// Where its header is, and how far a layout by address moved __LINKEDIT from its place in the file.
    let header: Int, linkedit: Int

    init(_ b: [UInt8]) throws {
        guard let load = try? parsing(b, "kernelcache", { s in try MachO.load(&s) }), load.cputype == 12 else {
            throw SandboxPatch.Error.notMachO
        }
        bytes = b
        segs = load.segments
        header = 0
        linkedit = 0
    }

    /// A kernel laid out by address (KBoot.build): its header on a page near the start, each segment at its vmaddr less
    /// the kernel's base, so the file offsets its load commands name no longer hold.
    init(loaded b: [UInt8]) throws {
        let header = stride(from: 0, to: min(b.count, 0x10000), by: 0x1000).first { at in
            at + 8 <= b.count && Array(b[at..<at + 4]) == [0xCE, 0xFA, 0xED, 0xFE] && b[at + 4] == 12
        }
        guard let header,
            let load = try? parsing(
                b, "kernel",
                { s in
                    try s.seek(toAbsoluteOffset: header)
                    return try MachO.load(&s)
                }),
            let lowest = load.segments.filter({ $0.vmsize > 0 && $0.vmaddr > 0 }).map(\.vmaddr).min()
        else { throw SandboxPatch.Error.notMachO }
        let base = lowest & 0xF000_0000
        self.header = header
        linkedit =
            load.segments.first { $0.name == "__LINKEDIT" }.map { Int($0.vmaddr &- base) - Int($0.fileoff) } ?? 0
        bytes = b
        segs = load.segments.compactMap { segment in
            guard segment.vmaddr >= base, segment.vmsize > 0 else { return nil }
            var flat = segment
            flat.fileoff = segment.vmaddr &- base
            flat.filesize = min(segment.filesize, segment.vmsize)
            guard Int(flat.fileoff) + Int(flat.filesize) <= b.count else { return nil }
            flat.sections = segment.sections.map { section in
                var moved = section
                moved.offset = section.addr &- base
                return moved
            }
            return flat
        }
    }

    /// The Thumb halfword at `o`, which the caller has kept within the kext text it checked against the file.
    func u16(_ o: Int) -> UInt16 { UInt16(bytes[o]) | UInt16(bytes[o + 1]) << 8 }
    func u32(_ o: Int) -> UInt32 { UInt32(u16(o)) | UInt32(u16(o + 2)) << 16 }

    func addrToOff(_ a: UInt32) -> Int? {
        for s in segs where a >= s.vmaddr && a < s.vmaddr &+ s.vmsize && (a &- s.vmaddr) < s.filesize {
            return Int(s.fileoff &+ (a &- s.vmaddr))
        }
        return nil
    }
    func offToAddr(_ o: Int) -> UInt32? {
        for s in segs where o >= Int(s.fileoff) && o < Int(s.fileoff) + Int(s.filesize) {
            return s.vmaddr &+ UInt32(o - Int(s.fileoff))
        }
        return nil
    }

    /// `name`'s value in its symbol table (LC_SYMTAB).
    func symbol(_ name: String) -> UInt32? {
        var command = header + 28
        for _ in 0..<min(u32(header + 16), 256) {
            guard command + 24 <= bytes.count else { return nil }
            if u32(command) == 2 {
                let symbols = linkedit + Int(u32(command + 8))
                let count = Int(u32(command + 12))
                let strings = linkedit + Int(u32(command + 16))
                guard symbols >= 0, strings >= 0, symbols + 12 * count <= bytes.count else { return nil }
                let wanted = Array((name + "\0").utf8)
                for at in stride(from: symbols, to: symbols + 12 * count, by: 12) {
                    let string = strings + Int(u32(at))
                    if string + wanted.count <= bytes.count,
                        bytes[string..<(string + wanted.count)].elementsEqual(wanted)
                    {
                        return u32(at + 8)
                    }
                }
                return nil
            }
            command += Int(u32(command + 4))
        }
        return nil
    }

    func findCString(_ s: String) -> Int? {
        let needle = [UInt8]((s + "\0").utf8)
        guard let r = bytes.firstRange(of: needle) else { return nil }
        return r.lowerBound
    }

    /// The load address of the kext `bundle`, the first text of __PRELINK_INFO to have it (`>…<`: its own identifier, not
    /// another's dependency on it): the _PrelinkExecutableLoadAddr in the same kext dict as the bundle id. The key sits ahead of the id on 5.x-7.x but after it on 4.x, so take the
    /// occurrence nearest the id (its own dict's) rather than the last one before it (which on 4.x is the prior kext's).
    func kextLoadAddr(_ bundle: String = "com.apple.security.sandbox") -> UInt32? {
        guard
            let section = segs.lazy.flatMap(\.sections).first(where: {
                $0.name == "__info" && $0.segment == "__PRELINK_INFO"
            })
        else { return nil }
        let lo = min(Int(section.offset), bytes.count)
        let info = String(decoding: bytes[lo..<min(bytes.count, lo + Int(section.size))], as: UTF8.self)
        guard let idRange = info.range(of: bundle) else { return nil }
        let anchor = idRange.lowerBound
        let key = "_PrelinkExecutableLoadAddr</key><integer"
        var before: (Range<String.Index>, UInt32)?  // last occurrence before the id
        var after: (Range<String.Index>, UInt32)?  // first occurrence at or after the id
        var search = info.startIndex
        while let k = info.range(of: key, range: search..<info.endIndex) {
            if let gt = info.range(of: ">", range: k.upperBound..<info.endIndex),
                let lt = info.range(of: "<", range: gt.upperBound..<info.endIndex)
            {
                let hex = info[gt.upperBound..<lt.lowerBound].trimmingCharacters(in: .whitespaces)
                if hex.hasPrefix("0x"), let v = UInt32(hex.dropFirst(2), radix: 16) {
                    if k.lowerBound < anchor { before = (k, v) } else if after == nil { after = (k, v) }
                }
            }
            search = k.upperBound
        }
        guard let before else { return after?.1 }
        guard let after else { return before.1 }
        let distBefore = info.distance(from: before.0.upperBound, to: anchor)
        let distAfter = info.distance(from: anchor, to: after.0.lowerBound)
        return distBefore <= distAfter ? before.1 : after.1
    }

    /// The kext Mach-O's own __text (addr, size) given its load address.
    func kextText(_ kaddr: UInt32) -> (UInt32, UInt32)? {
        guard let koff = addrToOff(kaddr),
            let kext = try? parsing(
                bytes, "sandbox kext",
                { s in
                    try s.seek(toAbsoluteOffset: koff)
                    return try MachO.load(&s)
                }),
            let text = kext.segments.lazy.flatMap(\.sections).first(where: { $0.name == "__text" })
        else { return nil }
        return (text.addr, text.size)
    }
}

/// The kernel patch that lets a jailbroken device's launchd mount / read-write (its fstab's rw) from iOS 7 on, as the
/// jailbreaks' "remount" patch did: XNU's __mac_mount refuses the root volume unless the mount is read-only
/// (vfs_syscalls.c, SECURE_KERNEL: "Release kernels are not allowed to mount "/" as rw").
///
/// The check is the one place that tests a vnode's VROOT, then its mount's MNT_ROOTFS (0x4000, read as a byte: `tst
/// #0x40`), then the flags' MNT_RDONLY (1). Its last branch is patched: a `beq` to the refusal becomes a nop, a `bne`
/// past it is always taken.
enum RootMountPatch {
    enum Error: Swift.Error, CustomStringConvertible {
        case notFound(Int)
        var description: String {
            switch self {
            case .notFound(let n): "the kernel's refusal to mount / read-write was found \(n) times, not once"
            }
        }
    }

    struct Found {
        /// The branch's virtual address, its place in the file, and what goes there.
        let address: UInt32, offset: Int, patch: [UInt8]
        func write(into kernel: inout [UInt8]) {
            kernel.replaceSubrange(offset..<offset + patch.count, with: patch)
        }
    }

    static func locate(_ image: Image) throws -> Found {
        guard
            let text = image.segs.lazy.flatMap(\.sections).first(where: {
                $0.name == "__text" && $0.segment == "__TEXT"
            }),
            let start = image.addrToOff(text.addr), start + Int(text.size) <= image.bytes.count, text.size > 256
        else { throw Error.notFound(0) }
        /// `tst.w rN, #1`
        func testsOne(_ o: Int) -> Bool { image.u16(o) & 0xFFF0 == 0xF010 && image.u16(o + 2) == 0x0F01 }
        /// A conditional 16-bit branch's target.
        func target(_ o: Int) -> Int { o + 4 + 2 * Int(Int8(truncatingIfNeeded: image.u16(o))) }
        var found: [Found] = []
        for o in stride(from: start + 32, to: start + Int(text.size) - 64, by: 2) {
            // ldrb.w rA, [rB, #n] of mnt_flag's second byte (+0x3D through iOS 9, +0x39 and +0x41 on 10); tst.w rA, #0x40
            guard image.u16(o) & 0xFFF0 == 0xF890, [0x39, 0x3D, 0x41].contains(image.u16(o + 2) & 0xFFF),
                image.u16(o + 4) == 0xF010 | image.u16(o + 2) >> 12, image.u16(o + 6) == 0x0F40,
                stride(from: o - 26, to: o, by: 2).contains(where: testsOne)
            else { continue }
            // the root volume's path: past a beq, or where a bne goes (9.0)
            let root: Int
            switch image.u16(o + 8) & 0xFF00 {
            case 0xD000: root = o + 10
            case 0xD100: root = target(o + 8)
            default: continue
            }
            guard root >= start, root + 40 <= start + Int(text.size) else { continue }
            guard let readOnly = stride(from: root, to: root + 32, by: 2).first(where: testsOne) else {
                // 7.0's first beta turns the mount into an update (orr.w rN, rN, #MNT_UPDATE) and refuses nothing
                if stride(from: root, to: root + 16, by: 2).contains(where: {
                    image.u16($0) & 0xFFF0 == 0xF440 && image.u16($0 + 2) & 0xF0FF == 0x3080
                }), let address = image.offToAddr(root) {
                    found.append(Found(address: address, offset: root, patch: []))
                }
                continue
            }
            let at = readOnly + 4
            let branch = image.u16(at)
            let patch: [UInt8]
            if branch & 0xFF00 == 0xD100 {  // bne past the refusal: b, the same distance
                let distance = (target(at) - at - 4) / 2 & 0x7FF
                patch = [UInt8(distance & 0xFF), 0xE0 | UInt8(distance >> 8)]
            } else if branch & 0xFF00 == 0xD000 {  // beq to it: nop
                patch = [0x00, 0xBF]
            } else if branch & 0xFBC0 == 0xF000, image.u16(at + 2) & 0xD000 == 0x8000 {  // beq.w: nop; nop
                patch = [0x00, 0xBF, 0x00, 0xBF]
            } else {
                continue
            }
            guard let address = image.offToAddr(at) else { continue }
            found.append(Found(address: address, offset: at, patch: patch))
        }
        guard found.count == 1 else { throw Error.notFound(found.count) }
        return found[0]
    }
}
