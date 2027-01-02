// Test case for refinement by `==` when a value satisfies two qualifiers whose only common subtype
// is
// @SignatureBottom.  The refined type must not be @SignatureBottom.

import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.checker.signature.qual.PolySignature;
import org.checkerframework.checker.signature.qual.PrimitiveType;

public class EqualToPolySignature {

  void requiresPrimitiveType(@PrimitiveType String s) {}

  void equalToPoly(@PolySignature String p, @FullyQualifiedName String f) {
    if (p == f) {
      // :: error: [argument]
      requiresPrimitiveType(p);
      // :: error: [argument]
      requiresPrimitiveType(f);
    }
  }
}
