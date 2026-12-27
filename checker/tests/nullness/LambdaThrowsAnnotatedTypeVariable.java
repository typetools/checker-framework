// Tests that type argument inference uses the annotations on a type variable in a `throws` clause.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public abstract class LambdaThrowsAnnotatedTypeVariable<X extends @NonNull Exception> {

  interface ThrowingRunnable<E extends @Nullable Exception> {
    void run() throws E;
  }

  interface ThrowingSupplier<T, E extends @Nullable Exception> {
    T get() throws E;
  }

  abstract <E extends @Nullable Exception> E thrown(ThrowingRunnable<E> r);

  abstract <T, E extends @Nullable Exception> E thrownBySupplier(ThrowingSupplier<T, E> s);

  abstract void throwsNullable() throws @Nullable X;

  abstract void throwsUnannotated() throws X;

  abstract <Y extends Exception> String methodThrowsNullable(Class<Y> c) throws @Nullable Y;

  abstract <Y extends Exception> String methodThrowsUnannotated(Class<Y> c) throws Y;

  void classTypeVariable() {
    // :: error: [dereference.of.nullable]
    thrown(() -> throwsNullable()).toString();
    thrown(() -> throwsUnannotated()).toString();
  }

  void methodTypeVariable(Class<X> c) {
    // :: error: [dereference.of.nullable]
    thrownBySupplier(() -> methodThrowsNullable(c)).toString();
    thrownBySupplier(() -> methodThrowsUnannotated(c)).toString();
  }
}
