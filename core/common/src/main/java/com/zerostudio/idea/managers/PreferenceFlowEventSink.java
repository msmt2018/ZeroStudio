package com.zerostudio.idea.managers;

/** Receives value-free preference mutations for typed Flow event adapters. */
public interface PreferenceFlowEventSink {
  void onPreferenceChanged(String key);

  void onPreferenceRemoved(String key);
}
