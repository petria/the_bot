package org.freakz.engine.data.service;

import org.freakz.common.model.dto.DataValues;
import org.freakz.common.model.dto.DataValuesModel;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.data.repository.impl.DataValuesRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DataValuesServiceImplTest {

  @TempDir
  Path tempDir;

  @Test
  void networkSnapshotCombinesHourlyRowsForSameNickAcrossChannels() throws Exception {
    ConfigService configService = mock(ConfigService.class);
    when(configService.getRuntimeDataFile("data_values.json"))
        .thenReturn(tempDir.resolve("data_values.json").toFile());
    DataValuesServiceImpl service = new DataValuesServiceImpl(
        configService, JsonMapper.builder().findAndAddModules().build());
    DataValuesRepository repository = mock(DataValuesRepository.class);
    ReflectionTestUtils.setField(service, "dataValuesRepository", repository);
    when(repository.findAllByNetworkAndKeyNameIsLike("ircnet", "GLUGGA_COUNT.*"))
        .thenReturn(List.of(
            value("NickA", "#one", "ircnet", "GLUGGA_COUNT_2026_20_12_10", "2"),
            value("nicka", "#two", "ircnet", "GLUGGA_COUNT_2026_20_12_11", "3"),
            value("NickB", "#one", "ircnet", "GLUGGA_COUNT_2026_20_12_10", "4")));

    List<DataValuesModel> result = service.getDataValuesAscForNetwork("ircnet", "GLUGGA_COUNT");

    assertThat(result).hasSize(2);
    assertThat(result.get(0).getNick()).isEqualTo("NickA");
    assertThat(result.get(0).getValue()).isEqualTo("5");
    assertThat(result.get(1).getNick()).isEqualTo("NickB");
    assertThat(result.get(1).getValue()).isEqualTo("4");
    verify(repository).findAllByNetworkAndKeyNameIsLike("ircnet", "GLUGGA_COUNT.*");
  }

  private DataValues value(String nick, String channel, String network, String key, String value) {
    DataValues data = new DataValues();
    data.setNick(nick);
    data.setChannel(channel);
    data.setNetwork(network);
    data.setKeyName(key);
    data.setValue(value);
    return data;
  }
}
