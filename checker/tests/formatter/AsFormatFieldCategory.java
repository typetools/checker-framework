// An argument to asFormat() that is an ordinary field of type ConversionCategory, or of a type
// variable bounded by ConversionCategory, is not an enum constant and does not name a category.

import org.checkerframework.checker.formatter.qual.ConversionCategory;
import org.checkerframework.checker.formatter.util.FormatUtil;

public class AsFormatFieldCategory<T extends ConversionCategory> {

  ConversionCategory category;

  T typeVarCategory;

  AsFormatFieldCategory(ConversionCategory category, T typeVarCategory) {
    this.category = category;
    this.typeVarCategory = typeVarCategory;
  }

  void ordinaryField() {
    // :: error: [format.asformat.indirect.arguments]
    FormatUtil.asFormat("%d", this.category);
  }

  void typeVarField() {
    // :: error: [format.asformat.indirect.arguments]
    FormatUtil.asFormat("%d", this.typeVarCategory);
  }

  void enumConstant() {
    FormatUtil.asFormat("%d", ConversionCategory.INT);
  }
}
