// A subclass of a JDK collection class is a collection, just like the JDK class.  This includes a
// user-defined class and a nested JDK class such as `ConcurrentHashMap.KeySetView`.

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class CollectionSubclasses {

  static class ResourceList<E extends @MustCallUnknown Object> extends ArrayList<E> {}

  // Without a @MustCallUnknown bound, the elements of a user-defined collection class cannot be
  // resources.
  static class PlainList<E> extends ArrayList<E> {}

  // :: error: type.argument
  void plainListOfResources(PlainList<Resource> list) {}

  // A method of a collection class whose elements cannot be resources may remove elements.
  static class PlainSet<E> extends HashSet<E> {
    void removeOld(E old) {
      remove(old);
    }
  }

  static class ResourceSet<E extends @MustCallUnknown Object> extends HashSet<E> {
    void removeOld(E old) {
      // :: error: method.invocation
      remove(old);
    }
  }

  static class ChainSet<T extends @MustCallUnknown Object, U extends T> extends HashSet<U> {
    void removeOld(U old) {
      // :: error: method.invocation
      remove(old);
    }
  }

  void leakArrayList() {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
  }

  void disposeArrayList() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void leakUserDefined() {
    ResourceList<Resource> list = new ResourceList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
  }

  void disposeUserDefined() {
    ResourceList<Resource> list = new ResourceList<>();
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void leakNestedJdkClass() {
    ConcurrentHashMap.KeySetView<Resource, Boolean> set = ConcurrentHashMap.newKeySet();
    // :: error: unfulfilled.collection.obligations
    set.add(new Resource());
  }

  void disposeNestedJdkClass() {
    ConcurrentHashMap.KeySetView<Resource, Boolean> set = ConcurrentHashMap.newKeySet();
    set.add(new Resource());
    for (Resource r : set) {
      r.close();
      r.flush();
    }
  }

  // A priority blocking queue may contain resources.
  void priorityBlockingQueueAcceptsResources() {
    PriorityBlockingQueue<Resource> q = new PriorityBlockingQueue<>();
  }
}
