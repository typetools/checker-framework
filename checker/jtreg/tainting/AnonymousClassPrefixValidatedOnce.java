/*
 * @test
 * @summary Test that an error in the prefix of the type that an anonymous class creation writes is
 *     reported once, even though that type is also the extends clause of the anonymous class.  The
 *     test uses -Awarns because javac suppresses a second error, but not a second warning, at a
 *     position.
 *
 * @compile/ref=AnonymousClassPrefixValidatedOnce.goal -XDrawDiagnostics -Anomsgtext -processor org.checkerframework.checker.tainting.TaintingChecker -Awarns AnonymousClassPrefixValidatedOnce.java
 */

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class AnonymousClassPrefixValidatedOnce {

  static class Outer<T> {
    class Inner {}

    void anonymous() {
      Object x = new Outer<@Tainted @Untainted String>.Inner() {};
    }

    void ok() {
      Object x = new Outer<@Tainted String>.Inner() {};
    }
  }
}
