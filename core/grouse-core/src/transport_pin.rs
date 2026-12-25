// SPDX-License-Identifier: AGPL-3.0-or-later

//! Match the exact self-signed leaf trusted by Goose Desktop. The pin replaces
//! CA/name validation only. rustls still checks possession of the private key.

use super::*;
use base64::{engine::general_purpose::STANDARD, Engine};
use rustls::crypto::{ring::default_provider, verify_tls12_signature, verify_tls13_signature};

#[derive(Debug)]
struct PinnedCertificate([u8; 32]);

impl ServerCertVerifier for PinnedCertificate {
    fn verify_server_cert(
        &self,
        leaf: &CertificateDer<'_>,
        _: &[CertificateDer<'_>],
        _: &ServerName<'_>,
        _: &[u8],
        _: UnixTime,
    ) -> Result<ServerCertVerified, rustls::Error> {
        let actual = ring::digest::digest(&ring::digest::SHA256, leaf.as_ref());
        if actual.as_ref() != self.0 {
            return Err(rustls::Error::General(
                "Goose server certificate does not match the saved SHA-256 pin".into(),
            ));
        }
        Ok(ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        verify_tls12_signature(
            message,
            cert,
            dss,
            &default_provider().signature_verification_algorithms,
        )
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, rustls::Error> {
        verify_tls13_signature(
            message,
            cert,
            dss,
            &default_provider().signature_verification_algorithms,
        )
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        default_provider()
            .signature_verification_algorithms
            .supported_schemes()
    }
}

pub(super) fn connector(pin: &str) -> Result<TlsConnector, AcpError> {
    let hash = pin
        .strip_prefix("sha256/")
        .and_then(|value| STANDARD.decode(value).ok())
        .and_then(|bytes| bytes.try_into().ok())
        .ok_or_else(|| {
            AcpError::internal_error()
                .data("Expected sha256/ and the base64 SHA-256 digest of the server certificate")
        })?;
    let config = ClientConfig::builder_with_provider(Arc::new(default_provider()))
        .with_safe_default_protocol_versions()
        .map_err(|e| AcpError::internal_error().data(e.to_string()))?
        .dangerous()
        .with_custom_certificate_verifier(Arc::new(PinnedCertificate(hash)))
        .with_no_client_auth();
    Ok(TlsConnector::from(Arc::new(config)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_the_pinned_leaf_matches() {
        let cert = CertificateDer::from(&b"test DER"[..]);
        let digest = ring::digest::digest(&ring::digest::SHA256, cert.as_ref());
        let verifier = PinnedCertificate(digest.as_ref().try_into().unwrap());
        let verify = |leaf: &CertificateDer<'_>| {
            verifier.verify_server_cert(
                leaf,
                &[],
                &ServerName::try_from("server").unwrap(),
                &[],
                UnixTime::now(),
            )
        };
        assert!(verify(&cert).is_ok());
        assert!(verify(&CertificateDer::from(&b"changed DER"[..])).is_err());
        assert!(connector(&format!("sha256/{}", STANDARD.encode(digest))).is_ok());
        assert!(connector("sha256/dGVzdA==").is_err());
        assert!(connector("not a pin").is_err());
    }
}
