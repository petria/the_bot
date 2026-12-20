package org.freakz.engine.commands.handlers.topcount;

import com.martiansoftware.jsap.JSAP;
import com.martiansoftware.jsap.JSAPException;
import com.martiansoftware.jsap.JSAPResult;
import com.martiansoftware.jsap.UnflaggedOption;
import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.engine.commands.annotations.HokanCommandHandler;
import org.freakz.engine.commands.annotations.HokanPrivateCommand;
import org.freakz.engine.commands.api.AbstractCmd;
import org.freakz.engine.dto.generated.GeneratedPageResponse;
import org.freakz.engine.services.api.ServiceRequestType;

import static org.freakz.engine.commands.util.StaticArgumentStrings.ARG_TOP_KEY;

@HokanCommandHandler
@HokanPrivateCommand
public class LivestatsCmd extends AbstractCmd {

  @Override
  public void initCommandOptions(JSAP jsap) throws JSAPException {
    jsap.setHelp(
        "Create a live network stats page. Optional counter: "
            + String.join(", ", TopCountsEnum.getPrettyNames()));

    jsap.registerParameter(
        new UnflaggedOption(ARG_TOP_KEY).setRequired(false).setGreedy(false));
  }

  @Override
  public String executeCommand(EngineRequest engineRequest, JSAPResult results) {
    GeneratedPageResponse response =
        doServiceRequest(engineRequest, results, ServiceRequestType.GenerateLiveCountsPage);
    if (response == null || response.getUrl() == null || !"OK".equals(response.getStatus())) {
      return response == null ? "Could not generate live counts page." : response.getStatus();
    }
    return String.format(
        "Live stats page: %s (expires in 7 days)", response.getUrl());
  }
}
