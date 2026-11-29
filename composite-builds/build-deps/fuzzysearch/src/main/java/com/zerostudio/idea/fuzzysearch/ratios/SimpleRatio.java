package com.zerostudio.idea.fuzzysearch.ratios;

import com.zerostudio.idea.diffutils.DiffUtils;
import com.zerostudio.idea.fuzzysearch.Ratio;
import com.zerostudio.idea.fuzzysearch.ToStringFunction;

public class SimpleRatio implements Ratio {

  /**
   * Computes a simple Levenshtein distance ratio between the strings
   *
   * @param s1 Input string
   * @param s2 Input string
   * @return The resulting ratio of similarity
   */
  @Override
  public int apply(String s1, String s2) {

    return (int) Math.round(100 * DiffUtils.getRatio(s1, s2));
  }

  @Override
  public int apply(String s1, String s2, ToStringFunction<String> sp) {
    return apply(sp.apply(s1), sp.apply(s2));
  }
}
