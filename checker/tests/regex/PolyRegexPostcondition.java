// Test case for a postcondition whose qualifier and the expression's previous qualifier have only
// @RegexBottom as a common subtype.  The postcondition's qualifier takes precedence.  The refined
// type must not be @RegexBottom, which is a subtype of every @Regex type.

import org.checkerframework.checker.regex.qual.PolyRegex;
import org.checkerframework.checker.regex.qual.Regex;
import org.checkerframework.checker.regex.util.RegexUtil;
import org.checkerframework.framework.qual.EnsuresQualifier;

public class PolyRegexPostcondition {

  void requiresRegex(@Regex String s) {}

  void requiresRegex5(@Regex(5) String s) {}

  @SuppressWarnings("regex:contracts.postcondition") // throws an exception if s is not a regex
  @EnsuresQualifier(expression = "#1", qualifier = Regex.class)
  void checkRegex(String s) {
    if (!RegexUtil.isRegex(s)) {
      throw new IllegalArgumentException(s);
    }
  }

  void conditional(@PolyRegex String p) {
    String s = p;
    // :: error: [argument]
    requiresRegex(s);
    if (RegexUtil.isRegex(s)) {
      requiresRegex(s);
      // :: error: [argument]
      requiresRegex5(s);
    } else {
      // :: error: [argument]
      requiresRegex(s);
    }
  }

  void unconditional(@PolyRegex String p) {
    String s = p;
    checkRegex(s);
    requiresRegex(s);
    // :: error: [argument]
    requiresRegex5(s);
  }

  void declaredPolyConditional(@PolyRegex String s) {
    if (RegexUtil.isRegex(s)) {
      // TODO: This is a false positive.  The store holds @Regex, but a use of `s` has its declared
      // type because the two are incomparable.
      // :: error: [argument]
      requiresRegex(s);
      // :: error: [argument]
      requiresRegex5(s);
    }
  }

  @PolyRegex String declaredPolyReturn(@PolyRegex String s) {
    if (RegexUtil.isRegex(s)) {
      return s;
    }
    return s;
  }
}
