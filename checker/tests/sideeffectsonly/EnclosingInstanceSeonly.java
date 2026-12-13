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
