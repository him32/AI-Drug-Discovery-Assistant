package org.example.springai.configuration;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class MultiModelConfig {

    @Value("${gemini.api.url}")
    private String geminiUrl;
    @Value("${gemini.api.key}")
    private String geminiApiKey;
    @Value("${gemini.api.completions.path}")
    private String geminiCompletitionPath;
    @Value("${gemini.api.model.name}")
    private String geminiModel;

    @Bean("geminiChatClient")
    public ChatClient getGeminiChatClient(){
        OpenAiApi openAiApi= OpenAiApi.builder().apiKey(geminiApiKey).baseUrl(geminiUrl).completionsPath(geminiCompletitionPath).build();
        OpenAiChatModel openAiChatModel=OpenAiChatModel.builder().openAiApi(openAiApi).defaultOptions(OpenAiChatOptions.builder().model(geminiModel).build()).build();
         return ChatClient.create(openAiChatModel);
    }

    @Bean("openaiChatClient")
    @Primary
    public ChatClient getOpenAIChatClient(OpenAiChatModel chatModel){
        return ChatClient.create(chatModel);
    }

}
