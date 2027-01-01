import FirmwareKit
import Foundation
do { try await Prep.run(CommandLine.arguments) } catch { print("ERROR: \(error)"); exit(1) }
