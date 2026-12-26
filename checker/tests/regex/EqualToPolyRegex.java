// Test case for refinement by `==` when a value satisfies two qualifiers whose only common subtype
// is
// @RegexBottom.  The refined type must not be @RegexBottom, which is a subtype of every @Regex
// type.

import org.checkerframework.checker.regex.qual.PolyRegex;
import org.checkerframework.checker.regex.qual.Regex;

public class EqualToPolyRegex {

  void requiresRegex5(@Regex(5) String s) {}

  void polyFirst(@PolyRegex String p, @Regex(1) String r) {
    if (p == r) {
      // :: error: [argument]
      requiresRegex5(p);
      // :: error: [argument]
      requiresRegex5(r);
    }
  }

  void polySecond(@PolyRegex String p, @Regex(1) String r) {
    if (r == p) {
      // :: error: [argument]
      requiresRegex5(p);
      // :: error: [argument]
      requiresRegex5(r);
    }
  }
}
