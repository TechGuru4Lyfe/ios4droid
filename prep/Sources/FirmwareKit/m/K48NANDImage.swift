import Glibc
import Foundation
let SEEK_DATA: Int32 = 3, SEEK_HOLE: Int32 = 4
enum K48NANDImage {
    /// The byte ranges of `fd` holding data (SEEK_DATA/SEEK_HOLE). Only ENXIO means nothing is left: a volume that
    /// can't answer (ENOTSUP) or any other failure leaves the rest counted as data, since skipping it loses it.
    static func dataExtents(_ fd: Int32, seek: (Int32, off_t, Int32) -> off_t = lseek) -> [Range<off_t>] {
        var extents: [Range<off_t>] = []
        var info = stat()
        guard fd >= 0, fstat(fd, &info) == 0 else { return extents }
        var offset: off_t = 0
        let total = off_t(info.st_size)
        while offset < total {
            let start = seek(fd, offset, SEEK_DATA)
            if start < 0, errno == ENXIO { break }
            guard start >= 0 else {
                extents.append(offset..<total)
                break
            }
            let end = seek(fd, start, SEEK_HOLE)
            guard end > start else {
                extents.append(start..<total)
                break
            }
            extents.append(start..<end)
            offset = end
        }
        return extents
    }

}
