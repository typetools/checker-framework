import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.testchecker.promotion.qual.NotPromoted;

// The Promotion Checker gives the qualifier @Promoted to the result of an unboxing conversion that
// is not part of an enhanced for loop.

public class OrdinaryUnboxingPromotion {

  void assignmentUnboxing(Integer boxed) {
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  // The explicit call `boxed.intValue()` is not an unboxing conversion, so its result is not
  // promoted.
  void explicitCallThenUnboxing(Integer boxed) {
    int z = boxed.intValue();
    @NotPromoted int w = z;
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  @SuppressWarnings("promotion:contracts.postcondition") // trusted; the body does not establish it
  @EnsuresQualifier(expression = "#1.intValue()", qualifier = NotPromoted.class)
  void ensureNotPromoted(Integer boxed) {}

  // The postcondition of `ensureNotPromoted` stores `@NotPromoted` for `boxed.intValue()`, and the
  // unboxing of `boxed` is a call with the same key.  The unboxing must adapt that stored value.
  // Unlike in `explicitCallThenUnboxing`, no explicit call `boxed.intValue()` precedes the
  // unboxing, so the store's value for that key comes only from the postcondition.  If the unboxing
  // used the stored `@NotPromoted` without adapting it, the assignment to `y` would type-check.
  void postconditionThenUnboxing(Integer boxed) {
    ensureNotPromoted(boxed);
    int x = boxed;
    // :: error: [assignment]
    @NotPromoted int y = x;
  }

  void noUnboxing(int unboxed) {
    int x = unboxed;
    @NotPromoted int y = x;
  }
}
