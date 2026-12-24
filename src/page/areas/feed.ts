import { first, variable, type Area } from "../area.ts";

/** The pages about one post, by the last part of their address. */
const ABOUT: Record<string, string> = { quotes: "quotes", retweets: "reposts" };

/** Home's topic tabs and timelines, reply order, articles and post pages. */
export const feed: Area = {
  lists: {
    tweetRetweetersQuery: response => {
      const id = variable(response, "tweetId");
      return id ? { key: `reposts:${id}`, fresh: first(response) } : null;
    },
  },
  place: path => {
    const [, id, part = ""] = /^\/\w+\/status\/(\d{1,20})\/(\w+)$/.exec(path) ?? [];
    return id && ABOUT[part] ? `${ABOUT[part]}:${id}` : "";
  },
};
