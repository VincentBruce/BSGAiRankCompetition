package com.bsgai.clickhouseops.repository.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import java.util.List;

public record DiagnosisRunPage(List<DiagnosisRun> items, long total) {
}
