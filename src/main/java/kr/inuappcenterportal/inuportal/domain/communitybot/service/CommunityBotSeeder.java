package kr.inuappcenterportal.inuportal.domain.communitybot.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@Profile("!test")
@ConditionalOnProperty(name = "app.community-bot.seed-enabled", havingValue = "true")
public class CommunityBotSeeder implements ApplicationRunner {

    private final CommunityBotService communityBotService;

    @Override
    public void run(ApplicationArguments args) {
        var bots = communityBotService.seedDefaultBots();
        log.info("Community bot default personas ready. total={}", bots.size());
    }
}
