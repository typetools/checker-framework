// Test case for an assignment whose right-hand side and target have only @RegexBottom as a common
// subtype.  After the assignment, a use of the target has the declared type of the target.  The
// programmer might have suppressed the warning at the assignment.

import org.checkerframework.checker.regex.qual.PolyRegex;
import org.checkerframework.checker.regex.qual.Regex;

public class IncompatibleAssignment {

  void requiresRegex(@Regex String s) {}

  @PolyRegex String suppressedDeclaration(@PolyRegex String p, @Regex String r) {
    @SuppressWarnings("regex:assignment") // test case
    @PolyRegex String s = r;
    return s;
  }

  @SuppressWarnings("regex:assignment") // test case
  @PolyRegex String suppressedAssignment(@PolyRegex String p, @Regex String r) {
    p = r;
    return p;
  }

  @SuppressWarnings("regex:assignment") // test case
  @PolyRegex String suppressedArrayElementAssignment(@PolyRegex String[] a, @Regex String r) {
    a[0] = r;
    return a[0];
  }

  @PolyRegex String erroneousAssignment(@PolyRegex String p, @Regex String r) {
    // :: error: [assignment]
    p = r;
    // :: error: [argument]
    requiresRegex(p);
    return p;
  }
}
