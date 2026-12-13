// An enclosing instance is reached through `this`, so `@SideEffectsOnly("this")` permits a method
// of an inner class to modify its enclosing instance.  For example, `remove()` of an iterator
// that is an inner class of a collection inherits `@SideEffectsOnly("this")` from
// `Iterator.remove()`, and it modifies the collection.

import java.util.Iterator;
import java.util.NoSuchElementException;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class EnclosingInstanceSeonly {

  int size;

  int modificationCount;

  Object[] elements = new Object[10];

  @SideEffectsOnly("this")
  void removeIndex(int index) {
    size--;
  }

  class Itor implements Iterator<Object> {
    int index;

    @Override
    public boolean hasNext() {
      return index < size;
    }

    @Override
    public Object next() {
      if (!hasNext()) {
        throw new NoSuchElementException();
      }
      return elements[index++];
    }

    @Override
    public void remove() {
      index--;
      EnclosingInstanceSeonly.this.removeIndex(index);
      modificationCount++;
      elements[index] = null;
    }

    // An explicit annotation, which does not depend on the annotations of the JDK.
    @SideEffectsOnly("this")
    void removeLast() {
      EnclosingInstanceSeonly owner = EnclosingInstanceSeonly.this;
      owner.size--;
      elements[size] = null;
      modificationCount++;
    }
  }

  class Child {
    // A caller of a constructor disregards the constructor's modifications of `this`, which is a
    // new object, so `this` does not cover the enclosing instance, which existed before the call.
    @SideEffectsOnly("this")
    Child() {
      EnclosingInstanceSeonly owner = EnclosingInstanceSeonly.this;
      // :: error: (purity.incorrect.sideeffectsonly)
      owner.size++;
      // :: error: (purity.incorrect.sideeffectsonly)
      modificationCount++;
    }

    // A constructor implicitly permits modification of `this`, but not of the enclosing instance.
    @SideEffectsOnly("#1")
    Child(int[] a) {
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }

  class Other {
    int count;

    // `this` is not reached through the enclosing instance.
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void modifyThis() {
      size++;
      // :: error: (purity.incorrect.sideeffectsonly)
      count++;
    }

    // The enclosing instance is not reached through a field of `this`.
    @SideEffectsOnly("this.count")
    void modifyEnclosing() {
      count++;
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }
}
