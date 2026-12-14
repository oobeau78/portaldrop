import Foundation
import CryptoKit

public enum CryptoBoxError: Error, LocalizedError, Equatable {
    case invalidKeyLength
    case invalidBase64
    case ciphertextTooShort
    case authenticationFailed

    public var errorDescription: String? {
        switch self {
        case .invalidKeyLength: return "AES-256 key must be 32 bytes."
        case .invalidBase64: return "Invalid base64 encoding."
        case .ciphertextTooShort: return "Ciphertext shorter than 16-byte GCM tag."
        case .authenticationFailed: return "AES-GCM decryption or authentication failed."
        }
    }
}

public struct EncryptedBlob: Sendable, Equatable {
    public let nonceB64: String
    public let ciphertextB64: String

    public init(nonceB64: String, ciphertextB64: String) {
        self.nonceB64 = nonceB64
        self.ciphertextB64 = ciphertextB64
    }
}

public enum CryptoBox {
    public static func generateKeyB64() -> String {
        let key = SymmetricKey(size: .bits256)
        return key.withUnsafeBytes { Data($0).base64EncodedString() }
    }

    public static func sha256Prefix12(_ input: String) -> String {
        let digest = SHA256.hash(data: Data(input.utf8))
        return digest.map { String(format: "%02x", $0) }.joined().prefix(12).lowercased()
    }

    public static func encrypt(plaintext: Data, key: Data, nonceData: Data? = nil) throws -> EncryptedBlob {
        guard key.count == 32 else { throw CryptoBoxError.invalidKeyLength }
        let symKey = SymmetricKey(data: key)
        let nonce: AES.GCM.Nonce
        if let nonceData {
            nonce = try AES.GCM.Nonce(data: nonceData)
        } else {
            nonce = AES.GCM.Nonce()
        }
        let sealed = try AES.GCM.seal(plaintext, using: symKey, nonce: nonce)
        let combinedCipherAndTag = sealed.ciphertext + sealed.tag
        return EncryptedBlob(
            nonceB64: Data(nonce).base64EncodedString(),
            ciphertextB64: combinedCipherAndTag.base64EncodedString()
        )
    }

    public static func decrypt(nonceB64: String, ciphertextB64: String, key: Data) throws -> Data {
        guard key.count == 32 else { throw CryptoBoxError.invalidKeyLength }
        guard let nonceBytes = Data(base64Encoded: nonceB64),
              let combined = Data(base64Encoded: ciphertextB64) else {
            throw CryptoBoxError.invalidBase64
        }
        guard combined.count >= 16 else {
            throw CryptoBoxError.ciphertextTooShort
        }
        let ciphertext = combined.prefix(combined.count - 16)
        let tag = combined.suffix(16)
        let symKey = SymmetricKey(data: key)
        do {
            let nonce = try AES.GCM.Nonce(data: nonceBytes)
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            return try AES.GCM.open(box, using: symKey)
        } catch {
            throw CryptoBoxError.authenticationFailed
        }
    }
}
