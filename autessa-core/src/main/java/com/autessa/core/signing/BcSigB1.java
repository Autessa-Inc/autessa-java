/*
 * Copyright 2026 Autessa, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.autessa.core.signing;

import java.math.BigInteger;
import java.security.SecureRandom;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.CryptoException;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.bouncycastle.math.ec.FixedPointCombMultiplier;

/**
 * The BouncyCastle calls behind {@link RequestSigningKey}, in one class so the rest of the client loads without
 * BouncyCastle on the class path (it is an optional dependency, needed only to sign).
 */
final class BcSigB1 {

  private static final X9ECParameters P256 = CustomNamedCurves.getByName("secp256r1");
  private static final ECDomainParameters DOMAIN =
      new ECDomainParameters(P256.getCurve(), P256.getG(), P256.getN(), P256.getH(), P256.getSeed());

  final MLDSAPrivateKeyParameters mldsa;
  final ECPrivateKeyParameters ec;
  final byte[] publicKey;

  private BcSigB1(MLDSAPrivateKeyParameters mldsa, ECPrivateKeyParameters ec, byte[] publicKey) {
    this.mldsa = mldsa;
    this.ec = ec;
    this.publicKey = publicKey;
  }

  static BigInteger order() {
    return P256.getN();
  }

  static BcSigB1 fromSeeds(byte[] mldsaSeed, byte[] ecScalar) {
    MLDSAPrivateKeyParameters pq = new MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_44, mldsaSeed);
    BigInteger d = new BigInteger(1, ecScalar);
    ECPrivateKeyParameters ec = new ECPrivateKeyParameters(d, DOMAIN);
    byte[] ecPub = new FixedPointCombMultiplier().multiply(DOMAIN.getG(), d).normalize().getEncoded(false);
    byte[] pqPub = pq.getPublicKeyParameters().getEncoded();
    byte[] pk = new byte[ecPub.length + pqPub.length];
    System.arraycopy(ecPub, 0, pk, 0, ecPub.length);
    System.arraycopy(pqPub, 0, pk, ecPub.length, pqPub.length);
    return new BcSigB1(pq, ec, pk);
  }

  /** P-256 over SHA-256 of {@code msg}, as {@code r || s} (64 bytes, never DER), with a random nonce. */
  byte[] signEcdsa(byte[] sha256, SecureRandom random) {
    ECDSASigner signer = new ECDSASigner();
    signer.init(true, new ParametersWithRandom(ec, random));
    BigInteger[] rs = signer.generateSignature(sha256);
    byte[] out = new byte[64];
    fixed(rs[0], out, 0);
    fixed(rs[1], out, 32);
    return out;
  }

  /** ML-DSA-44, pure, empty context, hedged with {@code random}. */
  byte[] signMlDsa(byte[] msg, SecureRandom random) {
    MLDSASigner signer = new MLDSASigner();
    signer.init(true, new ParametersWithRandom(mldsa, random));
    signer.update(msg, 0, msg.length);
    try {
      return signer.generateSignature();
    } catch (CryptoException e) {
      throw new IllegalStateException("ML-DSA-44 signing failed", e);
    }
  }

  private static void fixed(BigInteger v, byte[] out, int off) {
    byte[] b = v.toByteArray();
    int start = b.length > 32 ? b.length - 32 : 0;
    int len = b.length - start;
    System.arraycopy(b, start, out, off + 32 - len, len);
  }
}
