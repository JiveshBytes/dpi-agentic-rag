package tf.dpi.analysis.service;

import java.util.List;

import tf.dpi.analysis.dto.InvestigationReport;
import tf.dpi.analysis.dto.RetrievedLogEvidence;

public interface InvestigationReportGenerator {

    InvestigationReport generate(String question, List<RetrievedLogEvidence> evidence);
}
