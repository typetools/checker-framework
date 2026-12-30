// The `@SideEffectsOnly` annotations on `Library` come from `seonly.astub`.  One of them names a
// field that does not exist.  Besides the error at the declaration, the checker must also fail
// closed at each call site, rather than treat the callee as side-effecting less than it was
// declared to.  When `Library` is read from bytecode rather than compiled alongside this file,
// the call-site error is the only one reported.

package sideeffectsonly.stubfile;

import java.util.Iterator;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class UseSiteParseError {

  // Two errors are reported at the call, from two different places.
  // `purity.unparseable.sideeffectsonly` comes from checking this method's own annotation: the
  // checker cannot tell what `unparseable()` modifies, so it cannot confirm that this method
  // modifies only `#1`.  `flowexpr.parse.error.sideeffectsonly` comes from type refinement, which
  // reports the malformed annotation here because `Library` has no declaration under compilation to
  // report it at.
  @SideEffectsOnly("#1")
  void callUnparseable(Library lib) {
    // :: error: (purity.unparseable.sideeffectsonly)
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    lib.unparseable();
  }

  @SideEffectsOnly("#1")
  void callParseable(Library lib) {
    lib.parseable();
  }

  static int staticField;

  @SideEffectsOnly("#1")
  void lambdaForUnparseable(Library lib) {
    // `Callback.run`'s annotation cannot be parsed, so it does not say what the lambda's body may
    // modify.  Failing closed reports it here rather than leaving the body unchecked.
    // :: error: (flowexpr.parse.error.sideeffectsonly)
    Callback c = () -> staticField = 1;
  }

  abstract static class PureNextBase {
    @SideEffectFree
    public abstract Object next();
  }

  abstract static class PureAndMalformedNext extends PureNextBase
      implements Iterator<Object>, MalformedNext {}

  abstract static class PureAndMalformedIterable implements Iterable<Object> {
    @Override
    @SideEffectFree
    public abstract PureAndMalformedNext iterator();
  }

  @SideEffectsOnly("#1")
  void enhancedForOverMalformedNext(PureAndMalformedIterable iterable) {
    // The method that runs obeys the contract of `PureNextBase.next()`, so the loop modifies
    // nothing.  The malformed contract of `MalformedNext.next()` is nonetheless reported.
    // :: error: (purity.unparseable.sideeffectsonly)
    for (Object o : iterable) {}
  }
}
