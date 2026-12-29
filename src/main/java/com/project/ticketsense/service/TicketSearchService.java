package com.project.ticketsense.service;

import com.project.ticketsense.dto.SearchResult;
import com.project.ticketsense.dto.SimilarTicketProjection;
import com.project.ticketsense.entity.Ticket;
import com.project.ticketsense.repository.TicketEmbeddingRepository;
import com.project.ticketsense.repository.TicketRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class TicketSearchService {

    private static final double CONFIDENCE_THRESHOLD=0.3;

    private final EmbeddingService embeddingService;
    private final TicketEmbeddingRepository ticketEmbeddingRepository;
    private final TicketRepository ticketRepository;
    private final AiClient aiClient;

    public TicketSearchService(EmbeddingService embeddingService,
                               TicketEmbeddingRepository ticketEmbeddingRepository, TicketRepository ticketRepository,
                               AiClient aiClient) {
        this.embeddingService = embeddingService;
        this.ticketEmbeddingRepository = ticketEmbeddingRepository;
        this.ticketRepository=ticketRepository;
        this.aiClient = aiClient;
    }


    public SearchResult searchTickets(String questionText){
        List<SimilarTicketProjection> results=findSimilarTicket(questionText);

        if (results == null || results.isEmpty()) {
            return new SearchResult("No tickets exist yet to compare against.");
        }

        List<SimilarTicketProjection> goodMatches = new ArrayList<>();

        for (SimilarTicketProjection result : results) {
            if (result.getDistance() <= CONFIDENCE_THRESHOLD) {
                goodMatches.add(result);
            }
        }

        if (goodMatches.isEmpty()) {
            return new SearchResult("No similar ticket found.");
        } else {
            return new SearchResult(goodMatches);
        }
    }
    public List<SimilarTicketProjection> findSimilarTicket(String questionText){
        float[] vector=embeddingService.embed(questionText);
        String vectorString=toVectorString(vector);
        return ticketEmbeddingRepository.findNearestNeighbors(vectorString,5);
    }

    public String toVectorString(float[] vector) {
        StringBuilder sb = new StringBuilder();
        sb.append("[");

        for (int i = 0; i < vector.length; i++) {
            String val= String.valueOf(vector[i]);
            sb.append(val);
            if(i!=vector.length-1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    public List<Ticket> fetchFullTicket(List<SimilarTicketProjection> matches ){
        List<Ticket> tickets=new ArrayList<>();
        for(SimilarTicketProjection match :matches){
            Optional<Ticket> ticketOptional=ticketRepository.findById(match.getTicketId());
            ticketOptional.ifPresent(tickets::add);
        }
        return tickets;
    }

    public Ticket requestDataToModel(SearchResult searchResult){
        if(!searchResult.isMatchFound()){
            return null;
        }
        Optional<Ticket> topMatch=ticketRepository.findById(searchResult.getMatches().getFirst().getTicketId());

        return topMatch.orElse(null);

    }

    public String buildPrompt(String question , Ticket ticket){
        String prompt=String.format("""
                You are a support assistant. A user has asked a question. Below is a past support ticket that seems related, including how it was resolved.
                
                Only use the information in the ticket below to answer. If the ticket does not fully answer the question, say so honestly instead of guessing.
                
                User's question:
                "%s"
                
                Related ticket:
                Description: "%s"
                Resolution: "%s"
                
                Answer the user's question using the ticket above. Mention that this is based on a past resolved ticket.
                """,question,ticket.getDescription(),ticket.getSolution());
        return prompt;
    }

    public String generateAnswerForQuestion(String question){
        SearchResult searchResult=searchTickets(question);
        if(!searchResult.isMatchFound()){
            return searchResult.getMessage();
        }
        Ticket ticket=requestDataToModel(searchResult);
        if(ticket==null){
            return searchResult.getMessage();
        }

        String prompt=buildPrompt(question,ticket);
        return aiClient.getPromptResp(prompt);
    }
}
