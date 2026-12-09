// Test for bulk resource collection transfer, i.e., Collection::addAll, copy construction etc.

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class AddAllAndCopy {

  static void dispose(@OwningCollection Collection<Resource> c) {
    for (Resource r : c) {
      r.close();
      r.flush();
    }
  }

  void addAll(@OwningCollection List<Resource> src) {
    List<Resource> dst = new ArrayList<>();
    dst.addAll(src);
    dispose(dst);
  }

  void addAllAtIndex(@OwningCollection List<Resource> src) {
    List<Resource> dst = new ArrayList<>();
    dst.addAll(0, src);
    dispose(dst);
  }

  // `ArrayList.addAll` inherits the `@OwningCollection` parameter of `Collection.addAll`.
  void addAllToArrayList(@OwningCollection List<Resource> src) {
    ArrayList<Resource> dst = new ArrayList<>();
    dst.addAll(src);
    dispose(dst);
  }

  void addAllWithoutDisposal(@OwningCollection List<Resource> src) {
    List<Resource> dst = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    dst.addAll(src);
  }

  void copyConstructor(List<Resource> src) {
    List<Resource> copy = new ArrayList<>(src);
    copy.size();
  }

  void drainTo() {
    BlockingQueue<Resource> q = new LinkedBlockingQueue<>();
    List<Resource> dst = new ArrayList<>();
    q.drainTo(dst);
  }

  // An override of `addAll` takes ownership of its argument, as `Collection.addAll` does.
  static class PassesOn extends ArrayList<Resource> {
    @Override
    public boolean addAll(Collection<? extends Resource> c) {
      return super.addAll(c);
    }
  }

  static class Drops extends ArrayList<Resource> {
    @Override
    // :: error: unfulfilled.collection.obligations
    public boolean addAll(Collection<? extends Resource> c) {
      return false;
    }
  }

  static class Bag<E extends @MustCallUnknown Object> extends ArrayList<E> {
    @Override
    public boolean addAll(Collection<? extends E> c) {
      return super.addAll(c);
    }

    // The method discards the elements, so the receiver must have no obligation.
    void drop(@OwningCollectionWithoutObligation Bag<E> this) {
      clear();
    }
  }

  static class DroppingBag<E extends @MustCallUnknown Object> extends ArrayList<E> {
    @Override
    // :: error: unfulfilled.collection.obligations
    public boolean addAll(Collection<? extends E> c) {
      return false;
    }
  }

  void addAllToBag(@OwningCollection List<Resource> src) {
    Bag<Resource> b = new Bag<Resource>();
    b.addAll(src);
    dispose(b);
  }
}
