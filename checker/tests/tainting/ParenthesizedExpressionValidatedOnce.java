// An error in the type that a parenthesized cast, array creation, or class instance creation writes
// is reported once, even though both the assignment that contains it and the visitor method for the
// expression validate the type.  The opening parenthesis is on an earlier line than the expression
// within the parentheses, so that a second report, at the parenthesized expression, would be on a
// line that expects no error.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class ParenthesizedExpressionValidatedOnce {

  void cast(Object o) {
    Object x = (
        // :: error: (conflicting.annos)
        (@Tainted @Untainted String) o);
  }

  void newArray() {
    Object x = (
        // :: error: (conflicting.annos)
        new @Tainted @Untainted String[0]);
  }

  void newClass() {
    Object x = (
        // :: error: (conflicting.annos)
        new @Tainted @Untainted Object());
  }
}
