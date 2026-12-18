// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Like `RecordPatternInLoop.refinedReceiver`, but the binding variable without an explicit type is
// in a top-level class that follows another top-level class in the same compilation unit.  javac
// can attribute the second class after the Checker Framework has checked the first class.

import java.util.List;
import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class RecordPatternInLaterClass {

  // A use of an expression, which makes the factory examine the compilation unit while checking
  // this class.
  @Untainted String first(List<@Untainted String> l) {
    return l.get(0);
  }
}

record RecordPatternInLaterClassHolder(List<String> l) {
  @SuppressWarnings("tainting") // the field's type is not @PolyTainted
  public @PolyTainted List<@PolyTainted String> l(
      @PolyTainted RecordPatternInLaterClassHolder this) {
    return l;
  }
}

class RecordPatternInLaterClassUser {

  // The type argument of the type of `l` depends on the refined qualifier of `h`, which is
  // @Tainted on the second iteration.
  void refinedReceiver(
      @Untainted RecordPatternInLaterClassHolder u,
      @Tainted RecordPatternInLaterClassHolder t,
      boolean b) {
    RecordPatternInLaterClassHolder h = u;
    while (b) {
      if (h instanceof RecordPatternInLaterClassHolder(var l)) {
        // :: error: [assignment]
        @Untainted String z = l.get(0);
        // :: error: [assignment]
        @Untainted String w = l.get(0).trim();
      }
      h = t;
    }
  }
}
