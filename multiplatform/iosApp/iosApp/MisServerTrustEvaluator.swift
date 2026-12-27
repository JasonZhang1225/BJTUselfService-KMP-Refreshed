import Foundation
import Security
import CryptoKit

// ATS may reject a missing issuer before URLSession forwards a trust challenge.
// Supply the app's bundled intermediate in its own keychain, never as an anchor.
// No shared access group, cloud synchronization, credential reads or replacement.
@discardableResult
func prepareSchoolIntermediate(_ pem: String) -> OSStatus {
    let expectedDigest = "05dc9edc0fddfa975a1432ef806ec780078b5362ad45af76db15c907630db25d"
    let label = "BJTU GeoTrust G2 TLS CN 2022 CA1"
    let base64 = pem.split(separator: "\n").filter { !$0.hasPrefix("-----") }.joined()
    guard let der = Data(base64Encoded: base64),
          SHA256.hash(data: der).map({ String(format: "%02x", $0) }).joined() == expectedDigest,
          let issuer = SecCertificateCreateWithData(nil, der as CFData) else { return errSecDecode }
    let attributes: [CFString: Any] = [
        kSecClass: kSecClassCertificate,
        kSecValueRef: issuer,
        kSecAttrLabel: label,
        kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        kSecAttrSynchronizable: false,
    ]
    let status = SecItemAdd(attributes as CFDictionary, nil)
    guard status == errSecDuplicateItem else { return status }

    let query: [CFString: Any] = [
        kSecClass: kSecClassCertificate,
        kSecAttrLabel: label,
        kSecReturnRef: true,
        kSecMatchLimit: kSecMatchLimitAll,
    ]
    var result: CFTypeRef?
    let copyStatus = SecItemCopyMatching(query as CFDictionary, &result)
    guard copyStatus == errSecSuccess else { return copyStatus }
    let existing: [SecCertificate]
    if let list = result as? [SecCertificate] {
        existing = list
    } else if let ref = result, CFGetTypeID(ref) == SecCertificateGetTypeID() {
        existing = [ref as! SecCertificate]
    } else {
        existing = []
    }
    let matchesPinned = existing.contains { cert in
        let existingDer = SecCertificateCopyData(cert) as Data
        return SHA256.hash(data: existingDer).map { String(format: "%02x", $0) }.joined() == expectedDigest
    }
    if matchesPinned { return errSecSuccess }

    // Only replace entries carrying our own label when the stored DER differs from the pinned CA.
    let deleteQuery: [CFString: Any] = [
        kSecClass: kSecClassCertificate,
        kSecAttrLabel: label,
    ]
    let deleteStatus = SecItemDelete(deleteQuery as CFDictionary)
    guard deleteStatus == errSecSuccess || deleteStatus == errSecItemNotFound else { return deleteStatus }
    return SecItemAdd(attributes as CFDictionary, nil)
}


// Only the two observed incomplete chains. The issuer is never an anchor.
func schoolServerTrust(_ original: SecTrust, host: String, pem: String) -> SecTrust? {
    guard host == "mis.bjtu.edu.cn" || host == "citel.bjtu.edu.cn" else { return nil }

    // Read only the immutable leaf before evaluation. Evaluating the incomplete
    // chain first can block the URLSession challenge on an issuer download.
    guard let leaf = SecTrustGetCertificateAtIndex(original, 0) else { return nil }
    let base64 = pem.split(separator: "\n").filter { !$0.hasPrefix("-----") }.joined()
    var policies: CFArray?
    var repaired: SecTrust?
    guard let data = Data(base64Encoded: base64),
          let issuer = SecCertificateCreateWithData(nil, data as CFData),
          let issuerName = SecCertificateCopyNormalizedIssuerSequence(leaf),
          let subjectName = SecCertificateCopyNormalizedSubjectSequence(issuer),
          CFEqual(issuerName, subjectName),
          SecTrustCopyPolicies(original, &policies) == errSecSuccess,
          var checks = policies as? [SecPolicy] else { return nil }
    checks.append(SecPolicyCreateSSL(true, host as CFString))
    guard SecTrustCreateWithCertificates([leaf, issuer] as CFArray, checks as CFArray, &repaired) == errSecSuccess,
          let repaired, SecTrustEvaluateWithError(repaired, nil) else { return nil }
    return repaired
}

func misCredential(_ challenge: URLAuthenticationChallenge, _ pem: String) -> URLCredential? {
    let space = challenge.protectionSpace
    guard space.authenticationMethod == NSURLAuthenticationMethodServerTrust,
          space.port == 443, let original = space.serverTrust,
          let trust = schoolServerTrust(original, host: space.host.lowercased(), pem: pem) else { return nil }
    return URLCredential(trust: trust)
}
