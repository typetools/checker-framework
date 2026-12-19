// An explicitly typed lambda whose target has a `? super` wildcard type argument, where an
// occurrence of the type variable in the functional method's parameter types has a primary
// qualifier in one hierarchy.  That qualifier fixes only its own hierarchy, so the corresponding
// part of the lambda's parameter types still constrains the ground type argument's primary
// qualifier in the other hierarchy.

import java.util.List;
import org.checkerframework.framework.testchecker.h1h2checker.quals.*;

public class ExplicitlyTypedLambdaAnnotatedOccurrence {

  interface H2Occurrence<T extends @H1Top @H2Top Object> {
    void accept(List<@H2S1 T> xs, T y);
  }

  interface UnannotatedOccurrence<T extends @H1Top @H2Top Object> {
    void accept(List<T> xs, T y);
  }

  void annotatedInOneHierarchy() {
    // `xs` is at an invariant position, so the ground type argument is `@H1S1 @H2S1 String`, which
    // `y` also accepts.  `@H2S1` on the occurrence in `xs` does not affect hierarchy H1.
    H2Occurrence<? super @H1S1 @H2S1 String> a =
        (List<@H1S1 @H2S1 String> xs, @H1Top @H2S1 String y) -> {};
    UnannotatedOccurrence<? super @H1S1 @H2S1 String> b =
        (List<@H1S1 @H2S1 String> xs, @H1Top @H2S1 String y) -> {};
  }
}
