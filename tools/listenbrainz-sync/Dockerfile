FROM node:22-alpine
WORKDIR /app
COPY sync.mjs .
VOLUME /state
CMD ["node", "sync.mjs"]
