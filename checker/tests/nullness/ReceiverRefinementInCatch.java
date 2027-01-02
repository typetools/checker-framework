import org.checkerframework.checker.nullness.qual.Nullable;

// A call's NullPointerException for a null receiver must not carry a non-null refinement of the
// receiver into a catch block.
public class ReceiverRefinementInCatch {

  void m(@Nullable Object o) {
    try {
      // :: error: (dereference.of.nullable)
      o.toString();
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      o.hashCode();
    }
  }

  // The receiver is tested for nullness after the argument is evaluated, so p is non-null in the
  // handler.  The only path on which o may be null in the handler is the NullPointerException for
  // a null receiver; every other exceptional successor of the call has a non-null receiver.
  void receiverTestedAfterArgument(@Nullable Object o, @Nullable Object p) {
    try {
      // :: error: (dereference.of.nullable)
      o.equals(p = "");
    } catch (NullPointerException e) {
      p.toString();
      // :: error: (dereference.of.nullable)
      o.hashCode();
    }
  }

  @org.checkerframework.dataflow.qual.AssertMethod
  void check(boolean b) {}

  // If r is null, the call throws a NullPointerException whether or not the assertion fails.
  void assertMethodWithNullReceiver(@Nullable ReceiverRefinementInCatch r, @Nullable Object o) {
    try {
      // :: error: (dereference.of.nullable)
      r.check(o != null);
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      o.toString();
    }
  }

  // A failed assertion is thrown by the invoked method, so the receiver is non-null in a handler
  // for AssertionError, which does not catch the NullPointerException for a null receiver.
  void assertMethodFailureHandler(@Nullable ReceiverRefinementInCatch r, boolean ok) {
    try {
      // :: error: (dereference.of.nullable)
      r.check(ok);
    } catch (AssertionError e) {
      r.toString();
    }
  }

  static class Counter {
    int count;

    @org.checkerframework.dataflow.qual.AssertMethod
    @org.checkerframework.dataflow.qual.SideEffectsOnly("this.count")
    void check(boolean b) {
      count++;
    }

    @org.checkerframework.dataflow.qual.AssertMethod
    @org.checkerframework.dataflow.qual.SideEffectsOnly("this.count")
    int checkAndCount(boolean b) {
      return ++count;
    }
  }

  @Nullable Counter counter;

  // check() modifies only the counter's count, which cannot change the field `counter`.  So the
  // receiver is non-null in a handler for AssertionError.
  void assertMethodFailureHandlerDisjointEffects(boolean ok) {
    try {
      // :: error: (dereference.of.nullable)
      counter.check(ok);
    } catch (AssertionError e) {
      counter.toString();
    }
  }

  // As above, but the result of the call is widened from int to long.
  void assertMethodFailureHandlerDisjointEffectsWidened(boolean ok) {
    try {
      // :: error: (dereference.of.nullable)
      long n = counter.checkAndCount(ok);
    } catch (AssertionError e) {
      counter.toString();
    }
  }

  static boolean isOk(@Nullable Object o) {
    return true;
  }

  // An argument that reassigns the receiver prevents the refinement.
  void assertMethodFailureHandlerReassigned(@Nullable ReceiverRefinementInCatch r) {
    try {
      // :: error: (dereference.of.nullable)
      r.check(isOk(r = null));
    } catch (AssertionError e) {
      // :: error: (dereference.of.nullable)
      r.toString();
    }
  }

  void read() throws java.io.IOException {}

  // A null receiver causes a NullPointerException, which a handler for IOException does not catch.
  // So the receiver is non-null in that handler.
  void checkedExceptionHandler(@Nullable ReceiverRefinementInCatch r) {
    try {
      // :: error: (dereference.of.nullable)
      r.read();
    } catch (java.io.IOException e) {
      r.toString();
    }
  }

  void checkedAndRuntimeExceptionHandlers(@Nullable ReceiverRefinementInCatch r) {
    try {
      // :: error: (dereference.of.nullable)
      r.read();
    } catch (java.io.IOException e) {
      r.toString();
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      r.toString();
    }
  }

  @org.checkerframework.checker.nullness.qual.MonotonicNonNull ReceiverRefinementInCatch mono;

  // read() is not side-effect-free, but it cannot make a @MonotonicNonNull field null again.  A
  // null receiver causes a NullPointerException, which a handler for IOException does not catch.
  void monotonicFieldInCheckedExceptionHandler() {
    try {
      // :: error: (dereference.of.nullable)
      mono.read();
    } catch (java.io.IOException e) {
      mono.toString();
    }
    mono.toString();
  }

  void run() {}

  // A null receiver causes a NullPointerException at the method lookup, which a handler for
  // IllegalArgumentException does not catch.  An IllegalArgumentException comes from the invoked
  // method, so the receiver is non-null in that handler.
  void uncheckedExceptionHandler(@Nullable ReceiverRefinementInCatch r) {
    try {
      // :: error: (dereference.of.nullable)
      r.run();
    } catch (IllegalArgumentException e) {
      r.toString();
    }
  }

  void runtimeExceptionSubtypeAndNullPointerExceptionHandlers(@Nullable Object o) {
    try {
      // :: error: (dereference.of.nullable)
      o.toString();
    } catch (IllegalArgumentException e) {
      o.hashCode();
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      o.hashCode();
    }
  }

  // A null iterable causes a NullPointerException before iterator() runs.
  void enhancedForNullIterable(java.util.@Nullable List<Object> list) {
    try {
      // :: error: (iterating.over.nullable)
      for (Object o : list) {}
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      list.size();
    }
  }

  // An Error handler cannot catch the NullPointerException either.
  void errorHandler(@Nullable Object o) {
    try {
      // :: error: (dereference.of.nullable)
      o.toString();
    } catch (Error e) {
      o.hashCode();
    }
  }

  // As for a call in source code, the synthetic iterator() call of an enhanced for loop throws the
  // NullPointerException for a null iterable at its method lookup.  Every other exception from
  // the loop's iterator protocol comes from an invoked method, so the iterable is non-null in a
  // handler that cannot catch a NullPointerException.
  void enhancedForUncheckedExceptionHandler(@Nullable Iterable<Object> items) {
    try {
      // :: error: (iterating.over.nullable)
      for (Object x : items) {}
    } catch (IllegalArgumentException e) {
      items.toString();
    }
  }

  void enhancedForNullPointerExceptionHandler(@Nullable Iterable<Object> items) {
    try {
      // :: error: (iterating.over.nullable)
      for (Object x : items) {}
    } catch (NullPointerException e) {
      // :: error: (dereference.of.nullable)
      items.toString();
    }
  }

  void afterNormalCompletion(@Nullable Object o) {
    // :: error: (dereference.of.nullable)
    o.toString();
    // The call completed normally, so o is non-null.
    o.hashCode();
  }

  void accept(@Nullable Object o) {}

  // The receiver is evaluated before the argument, so the call succeeds, but afterward r is null.
  void argumentReassignsReceiver(@Nullable ReceiverRefinementInCatch r) {
    if (r == null) {
      return;
    }
    r.accept(r = null);
    // :: error: (dereference.of.nullable)
    r.toString();
  }

  @Nullable ReceiverRefinementInCatch f;

  void clearF() {
    f = null;
  }

  @org.checkerframework.dataflow.qual.SideEffectFree
  void sefAccept(@Nullable Object o) {}

  void argumentReassignsFieldReceiver() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(f = null);
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void argumentSideEffectOnFieldReceiver() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(clearFAndReturn());
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  @Nullable Object clearFAndReturn() {
    clearF();
    return null;
  }

  // The argument increments the index of the receiver, so afterward a[i] denotes a different
  // array element.
  void argumentIncrementsReceiverIndex(@Nullable ReceiverRefinementInCatch[] a, int i) {
    if (a[i] == null) {
      return;
    }
    a[i].sefAccept(i++);
    // :: error: (dereference.of.nullable)
    a[i].toString();
  }

  void argumentDecrementsReceiverIndex(@Nullable ReceiverRefinementInCatch[] a, int i) {
    if (a[i] == null) {
      return;
    }
    a[i].sefAccept(--i);
    // :: error: (dereference.of.nullable)
    a[i].toString();
  }

  @org.checkerframework.dataflow.qual.SideEffectFree
  static void sefUse(Object o, int x) {}

  // A later argument reassigns a variable in the index of an earlier argument, so afterward
  // a[i & 1] denotes a different array element.
  void argumentReassignsIndexOfEarlierArgument(@Nullable Object[] a, int i) {
    // :: error: (argument)
    sefUse(a[i & 1], i = 1);
    // :: error: (dereference.of.nullable)
    a[i & 1].toString();
  }

  void argumentDoesNotReassignReceiver(@Nullable Object o, @Nullable Object other) {
    // :: error: (dereference.of.nullable)
    o.equals(other = null);
    o.hashCode();
  }
}
