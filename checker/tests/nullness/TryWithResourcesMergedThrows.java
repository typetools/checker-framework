// When the type of a resource inherits several `close()` methods, none of which overrides
// another, the implicit `close()` call may throw only the checked exceptions that every one of
// them permits, after the throws clause of a generic `close()` is erased.  The implicit
// `close()` call terminates execution if any one of them is annotated @TerminatesExecution.  A
// resource whose type is an intersection type is an exception:  as javac does, the implicit
// `close()` call may throw what the `close()` of any component of the intersection type permits.

import java.io.FileNotFoundException;
import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.TerminatesExecution;

public class TryWithResourcesMergedThrows {
  abstract static class NoThrows {
    public abstract void close();
  }

  interface ThrowsIOException extends AutoCloseable {
    @Override
    void close() throws IOException;
  }

  abstract static class Both extends NoThrows implements ThrowsIOException {}

  void noCheckedException(Both b) {
    @Nullable Object o = null;
    try (Both r = b) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because close() throws no checked exception.
      o.toString();
    }
  }

  void checkedException(ThrowsIOException t) throws Exception {
    @Nullable Object o = null;
    try (ThrowsIOException r = t) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  abstract static class ThrowsIOExceptionClass {
    public abstract void close() throws IOException;
  }

  interface GenericClose {
    <E extends Exception> void close() throws E;
  }

  abstract static class GenericBoth extends ThrowsIOExceptionClass
      implements GenericClose, AutoCloseable {}

  // The throws clause of GenericClose.close() is erased to Exception, so close() may throw
  // IOException.
  void genericCheckedException(GenericBoth g) throws Exception {
    @Nullable Object o = null;
    try (GenericBoth r = g) {
    } catch (IOException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  abstract static class ThrowsClassTypeParameter<E extends Exception> implements AutoCloseable {
    @Override
    public abstract void close() throws E;
  }

  interface GenericIOExceptionClose<T> {
    <X extends IOException> void close() throws X;
  }

  // RawGenericBoth inherits GenericIOExceptionClose.close() from a raw supertype, so as a member of
  // RawGenericBoth it is not generic and throws IOException.  javac adapts the throws clauses to
  // that declaration, not to
  // ThrowsClassTypeParameter.close():  it erases `throws E` to `throws Exception`, so close()
  // throws IOException.
  @SuppressWarnings("rawtypes")
  abstract static class RawGenericBoth<E extends Exception> extends ThrowsClassTypeParameter<E>
      implements GenericIOExceptionClose {}

  <E extends Exception> void rawGenericCheckedException(RawGenericBoth<E> r) {
    @Nullable Object o = null;
    try (r) {
    } catch (IOException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  interface ThrowsTypeParameter<E extends Exception> extends AutoCloseable {
    @Override
    void close() throws E;
  }

  // close() has one declaration, whose throws clause is the receiver's type argument, so close()
  // throws no checked exception.
  void typeParameterThrows(ThrowsTypeParameter<RuntimeException> t) {
    @Nullable Object o = null;
    try (ThrowsTypeParameter<RuntimeException> r = t) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // This is dead code, because close() throws no checked exception.
      o.toString();
    }
  }

  void typeParameterThrowsIOException(ThrowsTypeParameter<IOException> t) {
    @Nullable Object o = null;
    try (ThrowsTypeParameter<IOException> r = t) {
    } catch (IOException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  interface AlsoThrowsTypeParameter<F extends Exception> extends AutoCloseable {
    @Override
    void close() throws F;
  }

  interface ThrowsTwoTypeParameters<E extends Exception, F extends Exception>
      extends ThrowsTypeParameter<E>, AlsoThrowsTypeParameter<F> {}

  // javac considers the two captured type variables unrelated, so it requires no handler for the
  // implicit close() call.  But `t` might be a ThrowsTwoTypeParameters<IOException, IOException>,
  // whose close() might throw IOException.
  void capturedTypeParametersThrow(ThrowsTwoTypeParameters<?, ?> t) {
    @Nullable Object o = null;
    try (ThrowsTwoTypeParameters<?, ?> r = t) {
    } catch (RuntimeException e) {
    } catch (Exception e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  interface ThrowsFileNotFoundException extends AutoCloseable {
    @Override
    void close() throws FileNotFoundException;
  }

  // The type of `r` is the intersection type `ThrowsIOException & ThrowsFileNotFoundException`.
  // For such a resource, javac resolves close() on each component and requires handling the
  // exceptions of each, so close() may throw IOException, though FileNotFoundException is the only
  // checked exception that both close() declarations permit.
  void intersectionTypeResource(Object x) {
    @Nullable Object o = null;
    try (var r = (ThrowsIOException & ThrowsFileNotFoundException) x) {
    } catch (FileNotFoundException e) {
    } catch (IOException e) {
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  abstract static class Terminates {
    @TerminatesExecution
    public abstract void close();
  }

  abstract static class TerminatesAutoCloseable extends Terminates implements AutoCloseable {}

  void terminatingClose() {
    @Nullable Object o = null;
    // The initializer is non-null, so close() is called.
    try (TerminatesAutoCloseable r =
        new TerminatesAutoCloseable() {
          @Override
          public void close() {
            throw new Error();
          }
        }) {}
    // This is dead code, because close() terminates execution.
    o.toString();
  }

  void mightThrowIOException() throws IOException {}

  void terminatingClosePrimaryException() {
    @Nullable Object o = null;
    // The initializer is non-null, so close() is called.
    try (TerminatesAutoCloseable r =
        new TerminatesAutoCloseable() {
          @Override
          public void close() {
            throw new Error();
          }
        }) {
      mightThrowIOException();
    } catch (IOException e) {
      // This is reachable:  the exception that close() throws is suppressed, and the IOException
      // is rethrown.
      // :: error: [dereference.of.nullable]
      o.toString();
    }
  }

  void terminatingCloseNullable(@Nullable TerminatesAutoCloseable t) {
    @Nullable Object o = null;
    try (TerminatesAutoCloseable r = t) {}
    // The resource might be null, and a null resource is not closed, so this is reachable.
    // :: error: [dereference.of.nullable]
    o.toString();
  }
}
