import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.testchecker.util.*;

// The FlowTestChecker does not override `getUnboxedAnnotations()`, so unboxing keeps each
// qualifier.  This test checks that the unboxing of `boxed` uses the store's value for the call
// `boxed.intValue()`, which has the same key in the store.  It complements
// `framework/tests/promotion/OrdinaryUnboxingPromotion.java`, which checks that unboxing adapts
// the store's value; there, the result would be the same if unboxing ignored the store's value.

public class UnboxingStoredQualifier {

  @EnsuresQualifier(expression = "#1.intValue()", qualifier = Odd.class)
  // :: error: [contracts.postcondition]
  void ensureOdd(Integer boxed) {
    // trusted; the body does not establish the postcondition
  }

  // The postcondition of `ensureOdd` stores `@Odd` for `boxed.intValue()`.  Neither the type
  // factory's value for the unboxing call nor the value of `boxed` is `@Odd`, so `@Odd` can come
  // only from the store.
  void postconditionThenUnboxing(Integer boxed) {
    ensureOdd(boxed);
    int x = boxed;
    @Odd int y = x;
  }

  void noPostcondition(Integer boxed) {
    int x = boxed;
    // :: error: [assignment]
    @Odd int y = x;
  }
}
