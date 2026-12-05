// The parameter that a @CreatesCollectionObligation method inserts: by default the last one, or the
// one that `element` names.

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class CreatesCollectionObligationElement {

  static class Slots<E extends @MustCallUnknown Object> extends ArrayList<E> {
    @CreatesCollectionObligation(element = "#1")
    void insertAt(E e, int index) {
      add(index, e);
    }

    @CreatesCollectionObligation
    // :: error: creates.collection.obligation.element
    void insertAtLast(E e, int index) {
      add(index, e);
    }

    @CreatesCollectionObligation(element = "#3")
    // :: error: creates.collection.obligation.element.missing
    void insertAtMissing(E e, int index) {
      add(index, e);
    }

    // A parameter whose type is a type variable bounded by a collection inserts all of its
    // elements.
    @CreatesCollectionObligation
    <C extends List<E>> void insertAll(C elements) {}

    // The parameter number is larger than Integer.MAX_VALUE.
    @CreatesCollectionObligation(element = "#2147483648")
    // :: error: creates.collection.obligation.element.missing
    void insertAtOverflow(E e, int index) {
      add(index, e);
    }
  }

  // A map has no element type, but the inserted parameter must still exist.
  static class Registry<V extends @MustCallUnknown Object> extends HashMap<String, V> {
    @CreatesCollectionObligation(element = "#2")
    void register(String key, V value) {}

    @CreatesCollectionObligation(element = "#9")
    // :: error: creates.collection.obligation.element.missing
    void registerMissing() {}
  }

  // The annotation is permitted only on an instance method of a collection.
  static class NotACollection {
    @CreatesCollectionObligation(element = "#2")
    // :: error: creates.collection.obligation.target
    static void addNothing() {}

    @CreatesCollectionObligation
    // :: error: creates.collection.obligation.target
    void add(Resource r) {}
  }

  static class StaticInCollection<E extends @MustCallUnknown Object> extends ArrayList<E> {
    @CreatesCollectionObligation
    // :: error: creates.collection.obligation.target
    static <T extends @MustCallUnknown Object> void addTo(ArrayList<T> list, T t) {}
  }

  void insertAtNotDisposed() {
    Slots<Resource> slots = new Slots<Resource>();
    // :: error: unfulfilled.collection.obligations
    slots.insertAt(new Resource(), 0);
  }

  void insertAtDisposed() {
    Slots<Resource> slots = new Slots<Resource>();
    slots.insertAt(new Resource(), 0);
    for (Resource r : slots) {
      r.close();
      r.flush();
    }
  }

  void offerWithTimeout() throws InterruptedException {
    BlockingQueue<Resource> queue = new LinkedBlockingQueue<>();
    // If offer is interrupted, the resource is not inserted.
    // :: error: required.method.not.called
    // :: error: unfulfilled.collection.obligations
    queue.offer(new Resource(), 1, TimeUnit.SECONDS);
  }

  void putFirst() throws InterruptedException {
    BlockingDeque<Resource> deque = new LinkedBlockingDeque<>();
    // If putFirst is interrupted, the resource is not inserted.
    // :: error: required.method.not.called
    // :: error: unfulfilled.collection.obligations
    deque.putFirst(new Resource());
  }

  void insertElementAt() {
    Vector<Resource> vector = new Vector<>();
    // :: error: unfulfilled.collection.obligations
    vector.insertElementAt(new Resource(), 0);
  }
}
