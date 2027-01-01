/*
 * @test
 * @summary Test that an error in the type that a parenthesized cast, array creation, or class
 *     instance creation writes is reported once, even though both the assignment that contains it
 *     and the visitor method for the expression validate the type.  The test uses -Awarns because
 *     javac suppresses a second error, but not a second warning, at a position.
 *
 * @compile/ref=ParenthesizedExpressionValidatedOnce.goal -XDrawDiagnostics -Anomsgtext -processor org.checkerframework.checker.tainting.TaintingChecker -Awarns ParenthesizedExpressionValidatedOnce.java
 */

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class ParenthesizedExpressionValidatedOnce {

  void cast(Object o) {
    Object x = ((@Tainted @Untainted String) o);
  }

  void newArray() {
    Object x = (new @Tainted @Untainted String[0]);
  }

  void newClass() {
    Object x = (new @Tainted @Untainted Object());
  }
}
