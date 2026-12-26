import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Top;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S2;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2Top;

// With -AinvariantArrays, inference relates the qualifiers of array component types in both
// directions.  The component type of the result of `arrOf` is a use of T that has a primary
// annotation in the H1 hierarchy only, so in the H2 hierarchy its qualifier is that of T.
public class InferArrayComponentAnnotatedUse {
  static <T extends @H1Top @H2Top Object> @H1S1 T[] arrOf(T t) {
    throw new RuntimeException();
  }

  static void test(@H1S1 @H2S1 Object o) {
    // T = @H2Top Object.
    @H1S1 @H2Top Object[] a1 = arrOf(o);
    // T = @H2S1 Object.
    @H1S1 @H2S1 Object[] a2 = arrOf(o);
    // No T is valid:  @H2S1 and @H2S2 are incomparable.
    // :: error: (assignment)
    @H1S1 @H2S2 Object[] a3 = arrOf(o);
  }
}
