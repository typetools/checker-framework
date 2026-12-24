/*
 * @test
 * @summary Test that an invalid type argument in a class instance creation is reported once.
 *
 * @compile/fail/ref=NewClassTwice.goal -XDrawDiagnostics -processor org.checkerframework.checker.tainting.TaintingChecker NewClassTwice.java
 */

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class NewClassTwice {
  static class G<S extends @Untainted Object> {}

  Object assigned = new G<@Tainted String>();

  void notAssigned() {
    new G<@Tainted String>();
  }
}
