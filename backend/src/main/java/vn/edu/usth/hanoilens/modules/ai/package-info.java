/**
 * Historical Q&A (RAG, Model 2): {@code POST /v1/ai/qa}. The backend owns retrieval (pgvector search over
 * knowledge_chunks, scoped to what the caller may see); the AI runtime only embeds the question and writes the
 * evidence-grounded answer. Owns tables: knowledge_chunks, qa_conversations, qa_messages.
 * Other modules: {@link vn.edu.usth.hanoilens.modules.destination.DestinationApi},
 * {@link vn.edu.usth.hanoilens.modules.visit.VisitApi}.
 */
@ApplicationModule(displayName = "AI")
package vn.edu.usth.hanoilens.modules.ai;

import org.springframework.modulith.ApplicationModule;
