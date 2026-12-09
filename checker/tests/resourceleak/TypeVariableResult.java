// The result of a call that returns a type variable T has the must-call type of T's upper bound.

import org.checkerframework.checker.mustcall.qual.*;

class TypeVariableResult {

  @InheritableMustCall("close")
  static class Resource {
    void close() {}
  }

  interface Source<T> {
    T get();
  }

  interface ResourceSource<T extends Resource> {
    T get();
  }

  interface UnknownSource<T extends @MustCallUnknown Object> {
    T get();
  }

  // T's bound has no must-call methods
  <T> void noMustCallBound(Source<T> source) {
    source.get();
  }

  // T's bound is a resource, and the result is closed.
  <T extends Resource> void resourceBoundClosed(ResourceSource<T> source) {
    source.get().close();
  }

  // T's bound is a resource, and the result is not closed.
  <T extends Resource> void resourceBoundLeaked(ResourceSource<T> source) {
    // :: error: required.method.not.called
    source.get();
  }

  // T might be a resource, so the result cannot be dropped.
  <T extends @MustCallUnknown Object> void unknownBound(UnknownSource<T> source) {
    // :: error: required.method.not.known
    source.get();
  }
}
