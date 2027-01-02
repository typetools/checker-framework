// When the type of a receiver inherits several abstract declarations of a method, none of which
// overrides another, javac gives a call the intersection of their throws clauses.  javac considers
// two type variables unrelated, but they might denote the same exception class at run time.

import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;

public class ExplicitCallMergedThrows {
  interface A<E extends Exception> {
    void m() throws E;

    void withArgument(String s) throws E;

    <X extends Exception> void generic() throws X;

    <X extends Exception> void genericAndClass(Class<X> c) throws X, E;
  }

  interface B<F extends Exception> {
    void m() throws F;

    void withArgument(String s) throws F;

    // Not merged with `A.withArgument(String)`.
    void withArgument(Integer i);

    <Y extends Exception> void generic() throws Y;

    <Y extends Exception> void genericAndClass(Class<Y> c) throws Y, F;
  }

  interface R<E extends Exception, F extends Exception> extends A<E>, B<F> {}

  // `r` might be an R<IOException, IOException>, whose m() might throw IOException.
  void captured(R<?, ?> r) {
    @Nullable Object o = null;
    try {
      r.m();
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  void capturedWithArgument(R<?, ?> r) {
    @Nullable Object o = null;
    try {
      r.withArgument("");
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  void otherOverload(R<?, ?> r) {
    @Nullable Object o = null;
    try {
      r.withArgument(1);
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because withArgument(Integer) throws no checked exception.
      o.toString();
    }
  }

  <T extends R<?, ?>> void typeVariableReceiver(T r) {
    @Nullable Object o = null;
    try {
      r.m();
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  abstract static class ImplicitReceiver<E extends Exception, F extends Exception>
      implements R<E, F> {
    void implicitReceiver() {
      @Nullable Object o = null;
      try {
        m();
      } catch (RuntimeException e) {
      } catch (Exception e) {
        // :: error: [dereference.of.nullable]
        o.toString();
      }
    }
  }

  // The type arguments are unrelated classes, so no checked exception is permitted by both.
  void noOverlap(R<IOException, InterruptedException> r) {
    @Nullable Object o = null;
    try {
      r.m();
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because m() throws no checked exception.
      o.toString();
    }
  }

  void unchecked(R<RuntimeException, ?> r) {
    @Nullable Object o = null;
    try {
      r.m();
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because m() throws no checked exception.
      o.toString();
    }
  }

  // javac infers RuntimeException for the type parameter of generic().
  void inferred(R<?, ?> r) {
    @Nullable Object o = null;
    try {
      r.generic();
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because generic() throws no checked exception.
      o.toString();
    }
  }

  void genericAndCaptured(R<?, ?> r) {
    @Nullable Object o = null;
    try {
      r.genericAndClass(RuntimeException.class);
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  void genericAndNoOverlap(R<IOException, InterruptedException> r) {
    @Nullable Object o = null;
    try {
      r.genericAndClass(RuntimeException.class);
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because genericAndClass() throws no checked exception.
      o.toString();
    }
  }
}
