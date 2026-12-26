import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Poly;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S2;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Top;

// With -AinvariantArrays, the type hierarchy compares the captured upper bounds of wildcards within
// array component types.  A captured upper bound is the greatest lower bound of the wildcard's
// bound and the declared bound of the type parameter.  If those two are incomparable, different
// wildcard bounds can have the same captured upper bound.
public class InferArrayWildcardIncomparable {
  interface S1Box<D extends @H1S1 Object> {}

  interface TopBox<D extends @H1Top Object> {}

  static <T extends @H1Top Object> void takeS1Boxes(S1Box<? extends T>[] boxes, T t) {}

  static <T extends @H1Top Object> void takeTopBoxes(TopBox<? extends T>[] boxes, T t) {}

  static <U> void takePolyS1Boxes(S1Box<? extends @H1Poly Object>[] boxes, @H1Poly Object p, U u) {}

  static void variable(
      S1Box<? extends @H1Bot Object>[] s1Boxes,
      TopBox<? extends @H1Bot Object>[] topBoxes,
      @H1Bot Object bot,
      @H1S1 Object s1,
      @H1S2 Object s2) {
    takeS1Boxes(s1Boxes, bot);
    // T = @H1S2 Object.  Both captured upper bounds are @H1Bot.
    takeS1Boxes(s1Boxes, s2);
    // No T is valid:  the captured upper bounds are @H1Bot and @H1S1.
    // :: error: (argument)
    takeS1Boxes(s1Boxes, s1);

    takeTopBoxes(topBoxes, bot);
    // No T is valid:  the captured upper bounds are @H1Bot and @H1S2.
    // :: error: (type.arguments.not.inferred)
    takeTopBoxes(topBoxes, s2);
  }

  static void qualifierVariable(S1Box<? extends @H1Bot Object>[] s1Boxes, @H1S2 Object s2) {
    // @H1Poly = @H1S2.  Both captured upper bounds are @H1Bot.
    takePolyS1Boxes(s1Boxes, s2, "u");
  }
}
