package org.example.springai.services;

import org.example.springai.configuration.MultiModelConfig;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ChatServices
{
    @Autowired
    MultiModelConfig multiModelConfig;



    private final ChatClient chatClient;

    public ChatServices(ChatModel chatModel)
    {
        this.chatClient = ChatClient.create(chatModel);
    }

    public String sendMessage(String message)
    {
        return chatClient.prompt().user(message).call().content();
    }


}
