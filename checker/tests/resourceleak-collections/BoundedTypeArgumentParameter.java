// Passing a resource collection to a method whose parameter's type argument is bounded by
// `@MustCallUnknown` such as `List<? extends @MustCallUnknown Object>`.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class BoundedTypeArgumentParameter {

  static void dispose(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
    }
  }

  static int countWildcard(List<? extends @MustCallUnknown Object> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object> int countTypeVariable(List<T> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object> int countUpperBoundedWildcard(List<? extends T> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object> int countLowerBoundedWildcard(List<? super T> list) {
    return list.size();
  }

  // The bound of `U` is the type variable `T`, whose bound is `@MustCallUnknown Object`.
  static <T extends @MustCallUnknown Object, U extends T> int countTypeVariableChain(List<U> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object, U extends T, V extends U>
      int countLongTypeVariableChain(List<V> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object, U extends T> int countUpperBoundedWildcardChain(
      List<? extends U> list) {
    return list.size();
  }

  static <T extends @MustCallUnknown Object, U extends T> int countLowerBoundedWildcardChain(
      List<? super U> list) {
    return list.size();
  }

  // The bound of `T` is written as `@MustCall({})`, so the chain from `U` holds no resources.
  static <T extends @MustCall({}) Object, U extends T> int countWrittenBoundChain(List<U> list) {
    return list.size();
  }

  int countWildcardInstance(List<? extends @MustCallUnknown Object> list) {
    return list.size();
  }

  <T extends @MustCallUnknown Object> int countUpperBoundedWildcardInstance(
      List<? extends T> list) {
    return list.size();
  }

  <T extends @MustCallUnknown Object> int countLowerBoundedWildcardInstance(List<? super T> list) {
    return list.size();
  }

  static class Counter {
    Counter(List<? extends @MustCallUnknown Object> list) {}
  }

  static class GenericCounter<E> {
    GenericCounter(List<? extends @MustCallUnknown Object> list) {}

    <U extends @MustCallUnknown Object> GenericCounter(List<? extends U> list, E e) {}
  }

  void passToStaticMethods(@OwningCollection List<Resource> resources) {
    countWildcard(resources);
    countTypeVariable(resources);
    countUpperBoundedWildcard(resources);
    countLowerBoundedWildcard(resources);
    dispose(resources);
  }

  void passToTypeVariableChains(@OwningCollection List<Resource> resources) {
    countTypeVariableChain(resources);
    countLongTypeVariableChain(resources);
    countUpperBoundedWildcardChain(resources);
    countLowerBoundedWildcardChain(resources);
    // :: error: type.arguments.not.inferred
    countWrittenBoundChain(resources);
    dispose(resources);
  }

  void passToInstanceMethods(@OwningCollection List<Resource> resources) {
    countWildcardInstance(resources);
    countUpperBoundedWildcardInstance(resources);
    countLowerBoundedWildcardInstance(resources);
    dispose(resources);
  }

  void passToConstructors(@OwningCollection List<Resource> resources) {
    new Counter(resources);
    new GenericCounter<String>(resources);
    new GenericCounter<String>(resources, "");
    dispose(resources);
  }
}
