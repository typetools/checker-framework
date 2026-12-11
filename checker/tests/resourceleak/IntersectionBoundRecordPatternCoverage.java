// @below-java25-jdk-skip-test

// Test that a type pattern whose type is a non-leftmost bound of a type variable does not match a
// null record component, so a record pattern that nests it has a remainder, and the switch can
// throw MatchException.  This test is not in IntersectionBoundSwitchCoverage.java because javac 21
// rejects its switch as not exhaustive.

import java.io.FileInputStream;
import java.io.IOException;

public class IntersectionBoundRecordPatternCoverage {

  static class Base {}

  interface Marker {}

  record Box<X>(X x) {}

  // `Marker m` is not unconditional for T, whose erasure is Base, so it does not match the null
  // component of `new Box<T>(null)`.  The switch throws MatchException for that value.  (It also
  // throws MatchException if the accessor throws an exception.)
  <T extends Base & Marker> int recordPattern(Box<T> box) throws IOException {
    // :: error: [required.method.not.called]
    FileInputStream s = new FileInputStream("x");
    int r =
        switch (box) {
          case Box<T>(Marker m) -> 1;
        };
    s.close();
    return r;
  }
}
