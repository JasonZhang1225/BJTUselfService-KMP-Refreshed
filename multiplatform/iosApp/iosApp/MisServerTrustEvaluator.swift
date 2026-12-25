import Foundation
import Security

// Keep URLSession's policies and the system roots. The bundled CA is only a chain candidate.
func misCredential(_ challenge: URLAuthenticationChallenge, _ pem: String) -> URLCredential? {
    let space = challenge.protectionSpace
    guard space.host.lowercased() == "mis.bjtu.edu.cn",
          space.authenticationMethod == NSURLAuthenticationMethodServerTrust,
          let original = space.serverTrust else { return nil }
    var failure: CFError?
    guard !SecTrustEvaluateWithError(original, &failure) else { return nil }
    #if DEBUG
    if let failure {
        print("mis.bjtu.edu.cn trust failure \(CFErrorGetDomain(failure) as String) \(CFErrorGetCode(failure))")
    }
    #endif
    guard let chain = SecTrustCopyCertificateChain(original) as? [SecCertificate],
          chain.count == 1, let leaf = chain.first else { return nil }

    let base64 = pem.split(separator: "\n").filter { !$0.hasPrefix("-----") }.joined()
    var policies: CFArray?
    var repaired: SecTrust?
    guard let data = Data(base64Encoded: base64),
          let issuer = SecCertificateCreateWithData(nil, data as CFData),
          SecTrustCopyPolicies(original, &policies) == errSecSuccess,
          var checks = policies as? [SecPolicy] else { return nil }
    checks.append(SecPolicyCreateSSL(true, space.host as CFString))
    guard SecTrustCreateWithCertificates([leaf, issuer] as CFArray, checks as CFArray, &repaired) == errSecSuccess,
          let repaired, SecTrustEvaluateWithError(repaired, nil) else { return nil }
    return URLCredential(trust: repaired)
}
