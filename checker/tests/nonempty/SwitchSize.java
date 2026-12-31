// Test refinement of a container by a switch on its size or on the index of an element.

import java.util.List;
import org.checkerframework.checker.nonempty.qual.NonEmpty;

public class SwitchSize {

  void emptyLabelFirst(List<String> list) {
    switch (list.size()) {
      case 0, 1 -> {
        // :: error: [assignment]
        @NonEmpty List<String> a = list;
      }
      default -> {
        @NonEmpty List<String> b = list;
      }
    }
  }

  void emptyLabelLast(List<String> list) {
    switch (list.size()) {
      case 1, 0 -> {
        // :: error: [assignment]
        @NonEmpty List<String> a = list;
      }
      default -> {
        @NonEmpty List<String> b = list;
      }
    }
  }

  void allLabelsNonEmpty(List<String> list) {
    switch (list.size()) {
      case 1, 2 -> {
        @NonEmpty List<String> a = list;
      }
      default -> {
        // :: error: [assignment]
        @NonEmpty List<String> b = list;
      }
    }
  }

  void singleLabels(List<String> list) {
    switch (list.size()) {
      case 0 -> {
        // :: error: [assignment]
        @NonEmpty List<String> a = list;
      }
      case 1 -> {
        @NonEmpty List<String> b = list;
      }
      default -> {
        @NonEmpty List<String> c = list;
      }
    }
  }

  static final int ZERO = 0;

  void nonLiteralLabel(List<String> list) {
    switch (list.size()) {
      case 1, ZERO -> {
        // :: error: [assignment]
        @NonEmpty List<String> a = list;
      }
      default -> {}
    }
  }

  void indexOfLabels(List<String> list, String s) {
    switch (list.indexOf(s)) {
      case 0, 1 -> {
        @NonEmpty List<String> a = list;
      }
      case 2, -1 -> {
        // :: error: [assignment]
        @NonEmpty List<String> b = list;
      }
      default -> {}
    }
  }
}
