/*
 * @test
 * @summary Test that an error in the type of an array creation is reported once, even though both
 *     the array creation and the assignment that contains it validate the type.
 *
 * @compile/fail/ref=NewArrayValidatedOnce.goal -XDrawDiagnostics -processor org.checkerframework.checker.tainting.TaintingChecker NewArrayValidatedOnce.java
 */

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class NewArrayValidatedOnce {

  Object field = new @Tainted @Untainted String[0];

  Object returned() {
    return new @Tainted @Untainted String[0];
  }

  void argument() {
    use(new @Tainted @Untainted String[0]);
  }

  void use(Object o) {}

  void notAssigned() {
    int n = new @Tainted @Untainted String[0].length;
  }
}
